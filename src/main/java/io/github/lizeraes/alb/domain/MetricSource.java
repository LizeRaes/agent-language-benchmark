package io.github.lizeraes.alb.domain;

import com.fasterxml.jackson.annotation.JsonValue;

public enum MetricSource {
    PROVIDER_REPORTED("provider_reported"),
    MEASURED("measured"),
    DERIVED("derived"),
    ESTIMATED("estimated"),
    UNAVAILABLE("unavailable");

    private final String id;

    MetricSource(String id) {
        this.id = id;
    }

    @JsonValue
    public String id() {
        return id;
    }

    public static MetricSource fromId(String value) {
        if (value == null || value.isBlank()) {
            return UNAVAILABLE;
        }
        for (MetricSource source : values()) {
            if (source.id.equalsIgnoreCase(value) || source.name().equalsIgnoreCase(value)) {
                return source;
            }
        }
        return UNAVAILABLE;
    }
}
