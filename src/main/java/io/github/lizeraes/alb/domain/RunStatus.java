package io.github.lizeraes.alb.domain;

import com.fasterxml.jackson.annotation.JsonValue;

public enum RunStatus {
    QUEUED("queued"),
    PREPARING("preparing"),
    AGENT_RUNNING("agent_running"),
    PAUSED("paused"),
    EVALUATING("evaluating"),
    SUCCEEDED("succeeded"),
    FAILED("failed"),
    CANCELLED("cancelled"),
    TIMED_OUT("timed_out"),
    SKIPPED("skipped"),
    INFRASTRUCTURE_ERROR("infrastructure_error"),
    INVALID("invalid");

    private final String id;

    RunStatus(String id) {
        this.id = id;
    }

    @JsonValue
    public String id() {
        return id;
    }

    public boolean terminal() {
        return this == SUCCEEDED
                || this == FAILED
                || this == CANCELLED
                || this == TIMED_OUT
                || this == SKIPPED
                || this == INFRASTRUCTURE_ERROR
                || this == INVALID;
    }

    public static RunStatus fromId(String value) {
        for (RunStatus status : values()) {
            if (status.id.equalsIgnoreCase(value) || status.name().equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown run status: " + value);
    }
}
