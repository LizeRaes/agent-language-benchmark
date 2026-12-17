package io.github.lizeraes.alb.domain;

import com.fasterxml.jackson.annotation.JsonValue;

public enum TaskCategory {
    FROM_SCRATCH("from_scratch", "Small implementation from scratch"),
    BUG_FIX("bug_fix", "Bug fix in an existing repository"),
    FEATURE_EXTENSION("feature_extension", "Feature extension in an existing repository"),
    REFACTORING("refactoring", "Refactoring"),
    MODERNIZATION("modernization", "Modernization"),
    VARIA("varia", "Varia");

    private final String id;
    private final String displayName;

    TaskCategory(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    @JsonValue
    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public static TaskCategory fromId(String value) {
        for (TaskCategory category : values()) {
            if (category.id.equalsIgnoreCase(value) || category.name().equalsIgnoreCase(value)) {
                return category;
            }
        }
        throw new IllegalArgumentException("Unknown task category: " + value);
    }
}
