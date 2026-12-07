package io.github.lizeraes.alb.domain;

import com.fasterxml.jackson.annotation.JsonValue;

public enum ToolingProfile {
    BASELINE("baseline", "Default agent setup without added language-specific MCP servers or skills"),
    ENHANCED("enhanced", "Reserved for future explicit additional tooling");

    private final String id;
    private final String description;

    ToolingProfile(String id, String description) {
        this.id = id;
        this.description = description;
    }

    @JsonValue
    public String id() {
        return id;
    }

    public String description() {
        return description;
    }

    public static ToolingProfile fromId(String value) {
        for (ToolingProfile profile : values()) {
            if (profile.id.equalsIgnoreCase(value) || profile.name().equalsIgnoreCase(value)) {
                return profile;
            }
        }
        throw new IllegalArgumentException("Unknown tooling profile: " + value);
    }
}
