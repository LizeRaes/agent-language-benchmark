package io.github.lizeraes.alb.agent;

import java.util.List;

public record AgentParameterSpec(
        String id,
        String label,
        String type,
        String description,
        List<String> options
) {
    public AgentParameterSpec {
        options = options == null ? List.of() : List.copyOf(options);
    }

    public static AgentParameterSpec text(String id, String label, String description) {
        return new AgentParameterSpec(id, label, "text", description, List.of());
    }

    public static AgentParameterSpec textarea(String id, String label, String description) {
        return new AgentParameterSpec(id, label, "textarea", description, List.of());
    }

    public static AgentParameterSpec checkbox(String id, String label, String description) {
        return new AgentParameterSpec(id, label, "checkbox", description, List.of());
    }

    public static AgentParameterSpec select(String id, String label, String description, List<String> options) {
        return new AgentParameterSpec(id, label, "select", description, options);
    }
}
