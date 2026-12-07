package io.github.lizeraes.alb.analysis.comparison;

public enum Weighting {
    EQUAL_TASK("equal_task"),
    EQUAL_STRATA("equal_strata"),
    HIERARCHICAL("hierarchical"),
    CUSTOM_CATEGORY("custom_category"),
    POOLED_OBSERVED("pooled_observed");

    private final String id;

    Weighting(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static Weighting fromId(String value) {
        if (value == null || value.isBlank()) {
            return EQUAL_TASK;
        }
        String key = value.trim().toLowerCase().replace('-', '_');
        for (Weighting weighting : values()) {
            if (weighting.id.equalsIgnoreCase(key) || weighting.name().equalsIgnoreCase(key)) {
                return weighting;
            }
        }
        throw new IllegalArgumentException("Unknown weighting: " + value);
    }
}
