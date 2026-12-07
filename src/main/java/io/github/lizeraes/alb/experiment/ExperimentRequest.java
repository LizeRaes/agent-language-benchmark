package io.github.lizeraes.alb.experiment;

import java.time.Duration;
import java.util.List;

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
        Duration batchTimeout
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
    }
}
