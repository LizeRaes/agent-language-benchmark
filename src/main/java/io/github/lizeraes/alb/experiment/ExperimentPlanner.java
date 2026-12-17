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
        Map<String, Option> mcpOptions = new LinkedHashMap<>();
        List<Dimension> dimensions = List.of(
                new Dimension("taskId", row -> tasks.stream().distinct().map(task -> option("taskId", task)).toList()),
                new Dimension("language", row -> languages.stream().distinct().map(language -> {
                    TaskDefinition task = (TaskDefinition) row.get("taskId");
                    return task.languages().containsKey(language) ? option("language", language)
                            : new Option(Map.of("language", language), "Task does not support " + language.displayName());
                }).toList()),
                new Dimension("skillId", row -> skillOptions(request, (LanguageId) row.get("language"))),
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
            LanguageSkill skill = (LanguageSkill) values.get("skillId");
            for (int attempt = 1; attempt <= request.repetitions(); attempt++) {
                for (boolean optimized : passes) {
                    attempts.add(new PlannedAttempt(((TaskDefinition) values.get("taskId")).id(),
                            (LanguageId) values.get("language"), (AgentId) values.get("agent"),
                            (String) values.get("model"), (ToolingProfile) values.get("toolingProfile"),
                            attempt, optimized, skill == null ? null : skill.id(), skill == null ? null : skills.displayName(skill),
                            (McpServers.Binding) values.get("mcp")));
                }
            }
        }
        return new Plan(List.copyOf(attempts), combinations, exclusions);
    }

    private List<Option> skillOptions(ExperimentRequest request, LanguageId language) {
        List<String> selected = request.languageSkills().get(language.id());
        if (selected == null) {
            return List.of(new Option(Map.of(), null));
        }
        if (selected.isEmpty()) {
            return List.of(excluded("Choose a skill or the baseline for " + language.displayName()));
        }
        List<Option> options = new ArrayList<>();
        for (String id : new LinkedHashSet<>(selected)) {
            if (SkillLabels.isWithout(id)) {
                if (options.stream().noneMatch(option -> option.exclusion() == null && option.values().isEmpty())) {
                    options.add(new Option(Map.of(), null));
                }
            } else {
                try {
                    options.add(option("skillId", skills.require(language, id)));
                } catch (IllegalArgumentException ex) {
                    options.add(excluded("Skill is unavailable for " + language.displayName()));
                }
            }
        }
        return options;
    }

    private List<Option> mcpOptions(ExperimentRequest request, LanguageId language, AgentId agent, Map<String, Option> resolved) {
        List<String> selected = request.languageMcp().get(language.id());
        if (selected == null) return List.of(new Option(Map.of(), null));
        if (selected.isEmpty()) return List.of(excluded("Choose an MCP server or Without MCP"));
        return selected.stream().distinct().map(name -> {
            if (name.isBlank()) return new Option(Map.of(), null);
            if (agent != AgentId.CODEX || mcp == null) return excluded("MCP is available with Codex CLI");
            return resolved.computeIfAbsent(language.id() + "\n" + name, key -> {
                try {
                    return option("mcp", mcp.resolve(language, name));
                } catch (IllegalArgumentException | IllegalStateException failure) {
                    return excluded(failure.getMessage());
                }
            });
        }).toList();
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
