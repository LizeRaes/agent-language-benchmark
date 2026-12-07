package io.github.lizeraes.alb.catalog;

import tools.jackson.databind.JsonNode;

public record TaskPerformanceSpec(
        String kind,
        int warmupIterations,
        int measuredIterations,
        int maxConcurrency
) {
    public TaskPerformanceSpec {
        if (kind == null || kind.isBlank()) {
            kind = "generic";
        }
        if (warmupIterations < 0) {
            warmupIterations = 0;
        }
        if (measuredIterations < 1) {
            measuredIterations = 1;
        }
        if (maxConcurrency < 1) {
            maxConcurrency = 1;
        }
    }

    public static TaskPerformanceSpec defaultsFor(String taskId) {
        if ("service-aggregator".equals(taskId)) {
            return new TaskPerformanceSpec("aggregator", 8, 40, 256);
        }
        if ("transaction-pipeline".equals(taskId)) {
            return new TaskPerformanceSpec("pipeline", 3, 5, 1);
        }
        if ("ledger-from-scratch".equals(taskId)) {
            return new TaskPerformanceSpec("ledger", 50, 200, 1);
        }
        if ("inventory-oversell".equals(taskId)) {
            return new TaskPerformanceSpec("inventory", 8, 40, 32);
        }
        if ("archive-extract".equals(taskId)) {
            return new TaskPerformanceSpec("archive", 3, 10, 1);
        }
        if ("order-rules-extension".equals(taskId)) {
            return new TaskPerformanceSpec("pricing", 5, 20, 1);
        }
        return new TaskPerformanceSpec("generic", 10, 30, 1);
    }

    public static TaskPerformanceSpec fromNode(String taskId, JsonNode node) {
        TaskPerformanceSpec fallback = defaultsFor(taskId);
        if (node == null || !node.isObject()) {
            return fallback;
        }
        return new TaskPerformanceSpec(
                node.path("kind").asString(fallback.kind()),
                node.path("warmupIterations").asInt(fallback.warmupIterations()),
                node.path("measuredIterations").asInt(fallback.measuredIterations()),
                node.path("maxConcurrency").asInt(fallback.maxConcurrency())
        );
    }
}
