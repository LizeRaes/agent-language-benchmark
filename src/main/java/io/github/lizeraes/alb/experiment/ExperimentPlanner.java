package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.agent.AgentRegistry;
import io.github.lizeraes.alb.catalog.LanguageSkill;
import io.github.lizeraes.alb.catalog.McpServers;
import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.ToolingProfile;
import io.github.lizeraes.alb.security.SecretRedactor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class ExperimentPlanner {

    private final TaskCatalog catalog;
    private final SkillCatalog skills;

    private final AgentRegistry agents;
    private final McpServers mcp;

    public ExperimentPlanner(TaskCatalog catalog, SkillCatalog skills) {
        this(catalog, skills, null, null);
    }

    @Autowired
    public ExperimentPlanner(TaskCatalog catalog, SkillCatalog skills, AgentRegistry agents, McpServers mcp) {
        this.catalog = catalog;
        this.skills = skills;
        this.agents = agents;
        this.mcp = mcp;
    }

    public record Plan(List<PlannedAttempt> attempts, int combinations, Map<String, Integer> exclusions) {}

    private record Option(Map<String, Object> values, String exclusion) {}

    private record Combination(Map<String, Object> values, String exclusion) {}

    private record Dimension(String id, Function<Map<String, Object>, List<Option>> choices) {}
    private record SkillSet(List<LanguageSkill> skills) {}
    private record McpSet(List<McpServers.Binding> servers) {}

    public List<PlannedAttempt> plan(ExperimentRequest request) {
        return design(request).attempts();
    }

    public Plan design(ExperimentRequest request) {
        if (request.reuseOnly()) {
            return new Plan(List.of(), 0, Map.of());
        }
        List<TaskDefinition> tasks = selectTasks(request);
        List<LanguageId> languages = selectLanguages(request, tasks);
        List<AgentId> selectedAgents = selectAgents(request);
        Map<String, Integer> exclusions = new LinkedHashMap<>();
        boolean factorial = Boolean.TRUE.equals(request.factorialSkills()) || Boolean.TRUE.equals(request.factorialMcp());
        Map<String, Option> mcpOptions = new LinkedHashMap<>();
        Map<LanguageId, List<Option>> skillChoices = new LinkedHashMap<>();
        List<Dimension> dimensions = List.of(
                new Dimension("taskId", row -> tasks.stream().distinct().map(task -> option("taskId", task)).toList()),
                new Dimension("language", row -> languages.stream().distinct().map(language -> {
                    TaskDefinition task = (TaskDefinition) row.get("taskId");
                    return task.languages().containsKey(language) ? option("language", language)
                            : new Option(Map.of("language", language), "Task does not support " + language.displayName());
                }).toList()),
                new Dimension("skillId", row -> skillChoices.computeIfAbsent((LanguageId) row.get("language"),
                        language -> skillOptions(request, language))),
                new Dimension("agent", row -> selectedAgents.stream().distinct().map(agent -> option("agent", agent)).toList()),
                new Dimension("mcp", row -> mcpOptions(request, (LanguageId) row.get("language"), (AgentId) row.get("agent"), mcpOptions)),
                new Dimension("model", row -> modelOptions(request, (AgentId) row.get("agent"), selectedAgents)),
                new Dimension("toolingProfile", row -> request.toolingProfiles().stream().map(ToolingProfile::fromId)
                        .distinct().map(profile -> option("toolingProfile", profile)).toList())
        );
        List<Combination> rows = List.of(new Combination(Map.of(), null));
        for (Dimension dimension : dimensions) {
            List<Combination> next = new ArrayList<>();
            for (Combination row : rows) {
                for (Option choice : dimension.choices().apply(row.values())) {
                    Map<String, Object> expanded = new LinkedHashMap<>(row.values());
                    expanded.putAll(choice.values());
                    String exclusion = row.exclusion();
                    if (exclusion == null && choice.exclusion() != null) {
                        exclusion = dimension.id() + ": " + choice.exclusion();
                    }
                    next.add(new Combination(expanded, exclusion));
                    if (factorial && next.size() > 20_000) {
                        throw new IllegalArgumentException("Narrow tasks, languages, or interventions to preview a smaller factorial batch.");
                    }
                }
            }
            rows = next;
        }
        List<Boolean> passes = request.performance().enabled() ? request.performance().agentPasses() : List.of(false);
        List<PlannedAttempt> attempts = new ArrayList<>();
        int combinations = 0;
        for (Combination row : rows) {
            if (row.exclusion() != null) {
                exclusions.merge(row.exclusion(), 1, Integer::sum);
                continue;
            }
            combinations++;
            var values = row.values();
            List<LanguageSkill> selectedSkills = values.get("skillId") instanceof SkillSet set ? set.skills() : List.of();
            List<McpServers.Binding> selectedServers = values.get("mcp") instanceof McpSet set ? set.servers() : List.of();
            String skillId = selectedSkills.isEmpty() ? null : selectedSkills.stream().map(LanguageSkill::id).collect(Collectors.joining("+"));
            String skillName = selectedSkills.isEmpty() ? null : selectedSkills.stream().map(skills::displayName).collect(Collectors.joining(" + "));
            for (int attempt = 1; attempt <= request.repetitions(); attempt++) {
                for (boolean optimized : passes) {
                    if (factorial && attempts.size() == 20_000) {
                        throw new IllegalArgumentException("Narrow tasks or interventions, or reduce repetitions for a smaller factorial batch.");
                    }
                    attempts.add(new PlannedAttempt(((TaskDefinition) values.get("taskId")).id(),
                            (LanguageId) values.get("language"), (AgentId) values.get("agent"),
                            (String) values.get("model"), (ToolingProfile) values.get("toolingProfile"),
                            attempt, optimized, skillId, skillName, selectedServers));
                }
            }
        }
        return new Plan(List.copyOf(attempts), combinations, exclusions);
    }

    private List<Option> skillOptions(ExperimentRequest request, LanguageId language) {
        boolean factorial = Boolean.TRUE.equals(request.factorialSkills());
        List<String> selected = request.languageSkills().get(language.id());
        if (selected == null || factorial && selected.isEmpty()) {
            return List.of(new Option(Map.of(), null));
        }
        if (selected.isEmpty()) {
            return List.of(excluded("Choose a skill or the baseline for " + language.displayName()));
        }
        List<Option> options = new ArrayList<>();
        List<LanguageSkill> available = new ArrayList<>();
        for (String id : new LinkedHashSet<>(selected)) {
            if (SkillLabels.isWithout(id)) {
                if (options.stream().noneMatch(option -> option.exclusion() == null && option.values().isEmpty())) {
                    options.add(new Option(Map.of(), null));
                }
            } else {
                try {
                    LanguageSkill skill = skills.require(language, id);
                    available.add(skill);
                    if (!factorial) options.add(option("skillId", new SkillSet(List.of(skill))));
                } catch (IllegalArgumentException ex) {
                    options.add(excluded("Skill is unavailable for " + language.displayName()));
                }
            }
        }
        if (factorial) {
            options.removeIf(option -> option.exclusion() == null);
            for (var subset : subsets(available.stream().sorted(java.util.Comparator.comparing(LanguageSkill::id)).toList())) {
                boolean duplicateFolder = subset.stream().map(LanguageSkill::workspaceDirectory).distinct().count() != subset.size();
                boolean duplicateName = subset.stream().map(LanguageSkill::invocationName).distinct().count() != subset.size();
                var rules = subset.stream().filter(skill -> skill.git() != null && skill.git().rulesPath() != null
                        && !skill.git().rulesPath().isBlank()).map(skill -> java.nio.file.Path.of(skill.git().rulesPath()).getFileName()).toList();
                options.add(duplicateFolder || duplicateName || rules.stream().distinct().count() != rules.size()
                        ? excluded("Selected skills have conflicting names or rules filenames")
                        : option("skillId", new SkillSet(subset)));
            }
        }
        return options;
    }

    private List<Option> mcpOptions(ExperimentRequest request, LanguageId language, AgentId agent, Map<String, Option> resolved) {
        boolean factorial = Boolean.TRUE.equals(request.factorialMcp());
        List<String> selected = request.languageMcp().get(language.id());
        if (selected == null || factorial && selected.isEmpty()) return List.of(new Option(Map.of(), null));
        if (selected.isEmpty()) return List.of(excluded("Choose an MCP server or Without MCP"));
        List<Option> options = selected.stream().distinct().map(name -> {
            if (name.isBlank()) return new Option(Map.of(), null);
            if (agent != AgentId.CODEX || mcp == null) return excluded("MCP is available with Codex CLI");
            return resolved.computeIfAbsent(language.id() + "\n" + name, key -> {
                try {
                    return option("mcp", new McpSet(List.of(mcp.resolve(language, name))));
                } catch (IllegalArgumentException | IllegalStateException failure) {
                    return excluded(failure.getMessage());
                }
            });
        }).toList();
        if (!factorial) return options;
        var available = options.stream().map(option -> option.values().get("mcp")).filter(McpSet.class::isInstance)
                .map(McpSet.class::cast).flatMap(set -> set.servers().stream())
                .sorted(java.util.Comparator.comparing(McpServers.Binding::name)).toList();
        var result = new ArrayList<>(options.stream().filter(option -> option.exclusion() != null).toList());
        for (var subset : subsets(available)) {
            result.add(subset.stream().map(McpServers.Binding::codexId).distinct().count() == subset.size()
                    ? option("mcp", new McpSet(subset)) : excluded("Selected MCP servers have conflicting Codex names"));
        }
        return result;
    }

    private static <T> List<List<T>> subsets(List<T> selected) {
        if (selected.size() > 8) throw new IllegalArgumentException("Select at most eight interventions per language for a factorial sweep.");
        List<List<T>> combinations = new ArrayList<>();
        combinations.add(List.of());
        for (T item : selected) {
            int current = combinations.size();
            for (int index = 0; index < current; index++) {
                var next = new ArrayList<>(combinations.get(index));
                next.add(item);
                combinations.add(List.copyOf(next));
            }
        }
        return combinations;
    }

    private List<Option> modelOptions(ExperimentRequest request, AgentId agent, List<AgentId> selectedAgents) {
        boolean explicit = request.agentModels().containsKey(agent.id());
        List<String> models = explicit ? request.agentModels().get(agent.id()) : request.models();
        if (models.isEmpty()) {
            return List.of(excluded("Choose a model or the default for " + agent.displayName()));
        }
        List<String> known = agents == null ? List.of() : agents.require(agent).suggestedModels();
        return models.stream().distinct().map(model -> {
            if (!model.isBlank() && (!model.matches("[a-zA-Z0-9_.:/@+\\-]{1,200}") || !model.equals(SecretRedactor.redact(model)))) {
                return excluded("Model identifier is invalid for " + agent.displayName());
            }
            boolean knownForOther = agents != null && java.util.Arrays.stream(AgentId.values())
                    .filter(other -> other != agent)
                    .anyMatch(other -> agents.require(other).suggestedModels().contains(model));
            if (!model.isBlank() && !known.contains(model)
                    && (knownForOther || (!explicit && selectedAgents.size() > 1))) {
                return excluded("Selected model is not assigned to " + agent.displayName());
            }
            return option("model", model);
        }).toList();
    }

    private static Option option(String id, Object value) {
        return new Option(Map.of(id, value), null);
    }

    private static Option excluded(String reason) {
        return new Option(Map.of(), reason);
    }

    private List<TaskDefinition> selectTasks(ExperimentRequest request) {
        if (request.runAll() || request.taskIds() == null || request.taskIds().isEmpty()) {
            return catalog.all();
        }
        return request.taskIds().stream().map(catalog::require).toList();
    }

    private List<LanguageId> selectLanguages(ExperimentRequest request, List<TaskDefinition> tasks) {
        if (request.languages() == null || request.languages().isEmpty()) {
            return tasks.stream()
                    .flatMap(task -> task.languages().keySet().stream())
                    .distinct()
                    .toList();
        }
        return request.languages().stream().map(LanguageId::fromId).toList();
    }

    private List<AgentId> selectAgents(ExperimentRequest request) {
        if (request.agents() == null || request.agents().isEmpty()) {
            return List.of(AgentId.values());
        }
        return request.agents().stream().map(AgentId::fromId).toList();
    }

}
