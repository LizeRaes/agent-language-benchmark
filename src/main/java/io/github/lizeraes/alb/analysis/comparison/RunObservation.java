package io.github.lizeraes.alb.analysis.comparison;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class RunObservation {

    private final String id;
    private final String taskId;
    private final String category;
    private final String language;
    private final String agent;
    private final String model;
    private final String performanceTrack;
    private final String experimentId;
    private final int attemptNumber;
    private final String status;
    private final Integer success;
    private final boolean archived;
    private final Instant createdAt;
    private final Map<String, Double> metrics;

    private RunObservation(Builder builder) {
        this.id = builder.id;
        this.taskId = builder.taskId;
        this.category = builder.category;
        this.language = builder.language;
        this.agent = builder.agent;
        this.model = builder.model == null || builder.model.isBlank() ? "default" : builder.model;
        this.performanceTrack = builder.performanceTrack == null || builder.performanceTrack.isBlank()
                ? "out_of_the_box"
                : builder.performanceTrack;
        this.experimentId = builder.experimentId;
        this.attemptNumber = builder.attemptNumber;
        this.status = builder.status;
        this.success = builder.success;
        this.archived = builder.archived;
        this.createdAt = builder.createdAt;
        Map<String, Double> copy = new LinkedHashMap<>(builder.metrics);
        Double added = copy.get("code.lines_added");
        Double removed = copy.get("code.lines_removed");
        if (added != null && removed != null && !copy.containsKey("code.lines_changed")) {
            copy.put("code.lines_changed", added + removed);
        }
        this.metrics = Map.copyOf(copy);
    }

    public String id() {
        return id;
    }

    public String taskId() {
        return taskId;
    }

    public String category() {
        return category;
    }

    public String language() {
        return language;
    }

    public String agent() {
        return agent;
    }

    public String model() {
        return model;
    }

    public String performanceTrack() {
        return performanceTrack;
    }

    public String experimentId() {
        return experimentId;
    }

    public int attemptNumber() {
        return attemptNumber;
    }

    public String status() {
        return status;
    }

    public Integer success() {
        return success;
    }

    public boolean archived() {
        return archived;
    }

    public boolean invalid() {
        return "invalid".equals(status);
    }

    public boolean infrastructure() {
        return "infrastructure_error".equals(status);
    }

    public boolean skipped() {
        return "skipped".equals(status);
    }

    public boolean active() {
        return List.of("queued", "preparing", "agent_running", "paused", "evaluating").contains(status);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Map<String, Double> metrics() {
        return metrics;
    }

    public boolean successful() {
        return success != null && success == 1;
    }

    public String groupKey(Dimension dimension) {
        return switch (dimension) {
            case LANGUAGE -> language;
            case AGENT -> agent;
            case TASK_TYPE -> category;
            case TASK -> taskId;
            case MODEL -> model;
            case BATCH -> experimentId == null ? "" : experimentId;
            case AGENT_LANGUAGE -> agent + " × " + language;
            case PERFORMANCE_TRACK -> performanceTrack;
        };
    }

    public String field(Dimension dimension) {
        return groupKey(dimension);
    }

    public String stratumKey(List<Dimension> controls) {
        if (controls == null || controls.isEmpty()) {
            return "all";
        }
        StringBuilder key = new StringBuilder();
        for (Dimension control : controls) {
            if (!key.isEmpty()) {
                key.append('|');
            }
            key.append(control.id()).append('=').append(field(control));
        }
        return key.toString();
    }

    public Double value(MetricSpec spec) {
        if (spec.composite()) {
            return null;
        }
        if (MetricCatalog.SUCCESS_RATE.equals(spec.id())) {
            return successful() ? 1.0 : 0.0;
        }
        for (String key : spec.keys()) {
            Double value = metrics.get(key);
            if (value != null && !value.isNaN()) {
                return value;
            }
        }
        return null;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String id;
        private String taskId = "task";
        private String category = "bug_fix";
        private String language = "java";
        private String agent = "claude-code";
        private String model = "default";
        private String performanceTrack = "out_of_the_box";
        private String experimentId = "batch";
        private int attemptNumber = 1;
        private String status = "succeeded";
        private Integer success = 1;
        private boolean archived;
        private Instant createdAt = Instant.parse("2026-01-01T00:00:00Z");
        private final Map<String, Double> metrics = new LinkedHashMap<>();

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder taskId(String taskId) {
            this.taskId = taskId;
            return this;
        }

        public Builder category(String category) {
            this.category = category;
            return this;
        }

        public Builder language(String language) {
            this.language = language;
            return this;
        }

        public Builder agent(String agent) {
            this.agent = agent;
            return this;
        }

        public Builder model(String model) {
            this.model = model;
            return this;
        }

        public Builder performanceTrack(String performanceTrack) {
            this.performanceTrack = performanceTrack;
            return this;
        }

        public Builder experimentId(String experimentId) {
            this.experimentId = experimentId;
            return this;
        }

        public Builder attemptNumber(int attemptNumber) {
            this.attemptNumber = attemptNumber;
            return this;
        }

        public Builder status(String status) {
            this.status = status;
            return this;
        }

        public Builder success(Integer success) {
            this.success = success;
            return this;
        }

        public Builder archived(boolean archived) {
            this.archived = archived;
            return this;
        }

        public Builder createdAt(Instant createdAt) {
            this.createdAt = createdAt;
            return this;
        }

        public Builder metric(String name, Double value) {
            if (value != null) {
                this.metrics.put(name, value);
            }
            return this;
        }

        public RunObservation build() {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Run id is required");
            }
            return new RunObservation(this);
        }
    }
}
