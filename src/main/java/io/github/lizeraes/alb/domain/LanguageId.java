package io.github.lizeraes.alb.domain;

import com.fasterxml.jackson.annotation.JsonValue;

public enum LanguageId {
    JAVA("java", "Java"),
    PYTHON("python", "Python"),
    TYPESCRIPT("typescript", "TypeScript / Node.js");

    private final String id;
    private final String displayName;

    LanguageId(String id, String displayName) {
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

    public static LanguageId fromId(String value) {
        for (LanguageId language : values()) {
            if (language.id.equalsIgnoreCase(value) || language.name().equalsIgnoreCase(value)) {
                return language;
            }
        }
        throw new IllegalArgumentException("Unknown language: " + value);
    }
}
