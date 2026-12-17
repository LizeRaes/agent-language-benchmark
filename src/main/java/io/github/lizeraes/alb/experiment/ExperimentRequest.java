package io.github.lizeraes.alb.experiment;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record ExperimentRequest(
        List<String> taskIds,
        List<String> languages,
        List<String> agents,
        List<String> models,
        List<String> toolingProfiles,
        int repetitions,
        int concurrency,
        Duration timeout,
        Double costBudgetUsd,
        boolean runAll,
        String name,
        PerformanceSettings performance,
        Duration batchTimeout,
        Map<String, List<String>> languageSkills,
        Map<String, List<String>> agentModels,
        List<String> reusedRunIds,
        String researchQuestion,
        String hypothesis,
        boolean reuseOnly,
        Map<String, List<String>> languageMcp,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean factorialSkills,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean factorialMcp
) {
    public ExperimentRequest(List<String> taskIds, List<String> languages, List<String> agents, List<String> models,
                             List<String> toolingProfiles, int repetitions, int concurrency, Duration timeout,
                             Double costBudgetUsd, boolean runAll, String name, PerformanceSettings performance,
                             Duration batchTimeout, Map<String, List<String>> languageSkills, Map<String, List<String>> agentModels,
                             List<String> reusedRunIds, String researchQuestion, String hypothesis, boolean reuseOnly,
                             Map<String, List<String>> languageMcp) {
        this(taskIds, languages, agents, models, toolingProfiles, repetitions, concurrency, timeout, costBudgetUsd,
                runAll, name, performance, batchTimeout, languageSkills, agentModels, reusedRunIds, researchQuestion,
                hypothesis, reuseOnly, languageMcp, false, false);
    }

    public ExperimentRequest(List<String> taskIds, List<String> languages, List<String> agents, List<String> models,
                             List<String> toolingProfiles, int repetitions, int concurrency, Duration timeout,
                             Double costBudgetUsd, boolean runAll, String name, PerformanceSettings performance,
                             Duration batchTimeout, Map<String, List<String>> languageSkills, Map<String, List<String>> agentModels,
                             List<String> reusedRunIds, String researchQuestion, String hypothesis, boolean reuseOnly) {
        this(taskIds, languages, agents, models, toolingProfiles, repetitions, concurrency, timeout, costBudgetUsd,
                runAll, name, performance, batchTimeout, languageSkills, agentModels, reusedRunIds,
                researchQuestion, hypothesis, reuseOnly, Map.of());
    }

    public ExperimentRequest(List<String> taskIds, List<String> languages, List<String> agents, List<String> models,
                             List<String> toolingProfiles, int repetitions, int concurrency, Duration timeout,
                             Double costBudgetUsd, boolean runAll, String name, PerformanceSettings performance,
                             Duration batchTimeout, Map<String, List<String>> languageSkills) {
        this(taskIds, languages, agents, models, toolingProfiles, repetitions, concurrency, timeout, costBudgetUsd,
                runAll, name, performance, batchTimeout, languageSkills, Map.of(), List.of(), null, null, false);
    }

    public ExperimentRequest {
        if (repetitions < 1) {
            repetitions = 1;
        }
        if (concurrency < 1) {
            concurrency = 1;
        }
        if (models == null || models.isEmpty()) {
            models = List.of("");
        }
        if (toolingProfiles == null || toolingProfiles.isEmpty()) {
            toolingProfiles = List.of("baseline");
        }
        if (name != null) {
            name = name.strip();
            if (name.isBlank()) {
                name = null;
            }
        }
        if (performance == null) {
            performance = PerformanceSettings.disabled();
        }
        languageSkills = copySelections(languageSkills);
        languageMcp = copySelections(languageMcp);
        agentModels = copySelections(agentModels);
        reusedRunIds = reusedRunIds == null ? List.of() : List.copyOf(reusedRunIds);
        factorialSkills = Boolean.TRUE.equals(factorialSkills) ? true : null;
        factorialMcp = Boolean.TRUE.equals(factorialMcp) ? true : null;
    }

    private static Map<String, List<String>> copySelections(Map<String, List<String>> selections) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        if (selections != null) {
            selections.forEach((key, values) -> copy.put(key, values == null ? List.of() : List.copyOf(values)));
        }
        return Map.copyOf(copy);
    }
}
