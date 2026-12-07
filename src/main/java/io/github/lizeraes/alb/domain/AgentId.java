package io.github.lizeraes.alb.domain;

import com.fasterxml.jackson.annotation.JsonValue;

public enum AgentId {
    CURSOR("cursor", "Cursor Agent CLI"),
    CODEX("codex", "Codex CLI"),
    CLAUDE_CODE("claude-code", "Claude Code CLI"),
    GEMINI("gemini", "Gemini CLI");

    private final String id;
    private final String displayName;

    AgentId(String id, String displayName) {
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

    public static AgentId fromId(String value) {
        for (AgentId agent : values()) {
            if (agent.id.equalsIgnoreCase(value) || agent.name().equalsIgnoreCase(value)) {
                return agent;
            }
        }
        throw new IllegalArgumentException("Unknown agent: " + value);
    }
}
