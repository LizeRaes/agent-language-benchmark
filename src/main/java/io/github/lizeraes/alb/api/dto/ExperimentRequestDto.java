package io.github.lizeraes.alb.api.dto;

import io.github.lizeraes.alb.experiment.PerformanceSettings;

import java.util.List;

public record ExperimentRequestDto(
        List<String> taskIds,
        List<String> languages,
        List<String> agents,
        List<String> models,
        List<String> toolingProfiles,
        Integer repetitions,
        Integer concurrency,
        String timeout,
        String batchTimeout,
        Double costBudgetUsd,
        Boolean runAll,
        String name,
        String description,
        PerformanceSettings performance
) {
}
