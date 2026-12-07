package io.github.lizeraes.alb.domain;

import com.fasterxml.jackson.annotation.JsonValue;

public enum AgentReadiness {
    READY("installed_authenticated", "Installed and authenticated"),
    INSTALLED("installed", "Installed"),
    AUTH_REQUIRED("installed_auth_required", "Installed but authentication required"),
    NOT_INSTALLED("not_installed", "Not installed"),
    UNSUPPORTED("unsupported", "Unsupported CLI version or configuration error");

    private final String id;
    private final String label;

    AgentReadiness(String id, String label) {
        this.id = id;
        this.label = label;
    }

    @JsonValue
    public String id() {
        return id;
    }

    public String label() {
        return label;
    }
}
