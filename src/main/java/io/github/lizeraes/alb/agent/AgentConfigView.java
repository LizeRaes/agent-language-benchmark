package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.analysis.ModelPriceBook;

import java.util.List;
import java.util.Map;

public record AgentConfigView(
        AgentStatus status,
        List<AgentParameterSpec> parameters,
        Map<String, String> defaultSettings,
        Map<String, String> settings,
        AgentModelDiscovery models,
        boolean updateSupported,
        String updateCommandHint,
        ModelPriceBook.AgentPricing pricing
) {
    public AgentConfigView {
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
        defaultSettings = defaultSettings == null ? Map.of() : Map.copyOf(defaultSettings);
        settings = settings == null ? Map.of() : Map.copyOf(settings);
        updateCommandHint = updateCommandHint == null ? "" : updateCommandHint;
        pricing = pricing == null ? ModelPriceBook.AgentPricing.empty() : pricing;
    }
}
