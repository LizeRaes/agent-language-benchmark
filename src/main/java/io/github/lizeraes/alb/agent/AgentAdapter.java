package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.execution.CancellationToken;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface AgentAdapter {

    AgentId id();

    AgentStatus probe();

    default AgentStatus quickProbe() {
        return probe();
    }

    List<String> suggestedModels();

    List<String> bundledTools();

    AgentExecutionResult execute(AgentExecutionRequest request, CancellationToken cancellation)
            throws IOException, InterruptedException;

    AgentTestResult smokeTest(java.nio.file.Path dataDir);

    default Optional<Path> executable() {
        return Optional.empty();
    }

    default List<AgentParameterSpec> parameters() {
        return List.of();
    }

    default Map<String, String> defaultSettings() {
        return Map.of();
    }

    default AgentModelDiscovery discoverModels() {
        List<String> models = suggestedModels();
        return new AgentModelDiscovery(
                models,
                "",
                models.isEmpty()
                        ? "This CLI does not expose a live model catalog. Type a model id if you want to pin one."
                        : "These are documented aliases. Refresh to query the CLI when it supports listing.",
                ""
        );
    }

    default boolean updateSupported() {
        return false;
    }

    default String updateCommandHint() {
        return "";
    }

    default AgentUpdateResult checkForUpdates() {
        return new AgentUpdateResult(false, "", "This CLI does not expose an update command.", "");
    }
}
