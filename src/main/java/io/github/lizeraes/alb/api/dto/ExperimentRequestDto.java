package io.github.lizeraes.alb.api.dto;

import io.github.lizeraes.alb.experiment.PerformanceSettings;

import java.util.List;
import java.util.Map;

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
        PerformanceSettings performance,
        Map<String, List<String>> languageSkills,
        Map<String, List<String>> agentModels,
        List<String> reusedRunIds,
        String researchQuestion,
        String hypothesis,
        Map<String, List<String>> parameterSelections,
        Boolean reuseOnly,
        Map<String, List<String>> languageMcp,
        Boolean factorialSkills,
        Boolean factorialMcp
) {
}
