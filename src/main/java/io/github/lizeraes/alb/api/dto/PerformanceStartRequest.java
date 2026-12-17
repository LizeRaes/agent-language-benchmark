package io.github.lizeraes.alb.api.dto;

import io.github.lizeraes.alb.experiment.PerformanceSettings;

import java.util.List;

public record PerformanceStartRequest(
        String runId,
        String batchId,
        String comparisonId,
        List<String> runIds,
        List<String> batchIds,
        PerformanceSettings performance,
        Integer targetMeasurements
) {
}
