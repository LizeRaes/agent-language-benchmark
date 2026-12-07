package io.github.lizeraes.alb.analysis.comparison;

import java.util.List;

public enum Dimension {
    LANGUAGE("language", "Language"),
    AGENT("agent", "Agent"),
    TASK_TYPE("category", "Task type"),
    TASK("task_id", "Benchmark task"),
    MODEL("model", "Model"),
    BATCH("experiment_id", "Batch"),
    AGENT_LANGUAGE("agent_language", "Agent × language"),
    PERFORMANCE_TRACK("performance_track", "Performance track");

    private final String id;
    private final String label;

    Dimension(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public static Dimension fromId(String value) {
        if (value == null || value.isBlank()) {
            return LANGUAGE;
        }
        String key = value.trim().toLowerCase().replace('-', '_');
        for (Dimension dimension : values()) {
            if (dimension.id.equalsIgnoreCase(key) || dimension.name().equalsIgnoreCase(key)
                    || dimension.name().replace("_", "").equalsIgnoreCase(key.replace("_", ""))) {
                return dimension;
            }
        }
        throw new IllegalArgumentException("Unknown comparison dimension: " + value);
    }

    public static List<Dimension> suggestedControls(Dimension compare) {
        return switch (compare) {
            case LANGUAGE -> List.of(AGENT, TASK, PERFORMANCE_TRACK);
            case AGENT -> List.of(LANGUAGE, TASK, PERFORMANCE_TRACK);
            case AGENT_LANGUAGE -> List.of(TASK, PERFORMANCE_TRACK);
            case TASK_TYPE -> List.of(AGENT, LANGUAGE, PERFORMANCE_TRACK);
            case MODEL -> List.of(AGENT, LANGUAGE, TASK, PERFORMANCE_TRACK);
            case TASK -> List.of(AGENT, LANGUAGE, PERFORMANCE_TRACK);
            case BATCH -> List.of(AGENT, LANGUAGE, TASK, PERFORMANCE_TRACK);
            case PERFORMANCE_TRACK -> List.of(AGENT, LANGUAGE, TASK);
        };
    }
}
