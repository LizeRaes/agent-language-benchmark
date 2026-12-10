package io.github.lizeraes.alb.experiment;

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
        Map<String, List<String>> languageSkills
) {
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
        if (languageSkills == null) {
            languageSkills = Map.of();
        } else {
            Map<String, List<String>> copy = new LinkedHashMap<>();
            languageSkills.forEach((language, skills) -> copy.put(language, skills == null ? List.of() : List.copyOf(skills)));
            languageSkills = Map.copyOf(copy);
        }
    }
}
