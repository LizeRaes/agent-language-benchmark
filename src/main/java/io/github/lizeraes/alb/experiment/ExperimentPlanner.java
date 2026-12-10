package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.LanguageSkill;
import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.ToolingProfile;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

@Component
public class ExperimentPlanner {

    private final TaskCatalog catalog;
    private final SkillCatalog skills;

    public ExperimentPlanner(TaskCatalog catalog, SkillCatalog skills) {
        this.catalog = catalog;
        this.skills = skills;
    }

    public List<PlannedAttempt> plan(ExperimentRequest request) {
        List<TaskDefinition> tasks = selectTasks(request);
        List<LanguageId> languages = selectLanguages(request, tasks);
        List<AgentId> agents = selectAgents(request);
        List<String> models = request.models() == null || request.models().isEmpty() ? List.of("") : request.models();
        List<ToolingProfile> profiles = request.toolingProfiles() == null || request.toolingProfiles().isEmpty()
                ? List.of(ToolingProfile.BASELINE)
                : request.toolingProfiles().stream().map(ToolingProfile::fromId).toList();
        int repetitions = Math.max(1, request.repetitions());
        List<Boolean> agentPasses = request.performance() != null && request.performance().enabled()
                ? request.performance().agentPasses()
                : List.of(false);
        List<PlannedAttempt> attempts = new ArrayList<>();
        for (TaskDefinition task : tasks) {
            for (LanguageId language : languages) {
                if (!task.languages().containsKey(language)) {
                    continue;
                }
                for (String skillId : skillIds(request, language)) {
                    LanguageSkill skill = SkillLabels.isWithout(skillId) ? null : skills.require(language, skillId);
                    String storedSkill = skill == null ? null : skill.id();
                    String skillName = skill == null ? null : skill.name();
                    for (AgentId agent : agents) {
                        for (String model : models) {
                            for (ToolingProfile profile : profiles) {
                                for (int attempt = 1; attempt <= repetitions; attempt++) {
                                    for (boolean agentOptimized : agentPasses) {
                                        attempts.add(new PlannedAttempt(
                                                task.id(),
                                                language,
                                                agent,
                                                model == null ? "" : model,
                                                profile,
                                                attempt,
                                                agentOptimized,
                                                storedSkill,
                                                skillName
                                        ));
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return attempts;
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

    private List<String> skillIds(ExperimentRequest request, LanguageId language) {
        List<String> selected = request.languageSkills() == null ? List.of() : request.languageSkills().get(language.id());
        if (selected == null || selected.isEmpty()) {
            return List.of("");
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (String raw : selected) {
            ids.add(SkillLabels.isWithout(raw) ? "" : skills.require(language, raw).id());
        }
        return List.copyOf(ids);
    }
}
