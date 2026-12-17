package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.McpServers;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.ToolingProfile;

import java.util.List;

public record PlannedAttempt(
        String taskId,
        LanguageId language,
        AgentId agent,
        String model,
        ToolingProfile toolingProfile,
        int attemptNumber,
        boolean agentOptimized,
        String skillId,
        String skillName,
        List<McpServers.Binding> mcpServers
) {
    public PlannedAttempt {
        mcpServers = mcpServers == null ? List.of() : List.copyOf(mcpServers);
    }

    public PlannedAttempt withAttemptNumber(int number) {
        return new PlannedAttempt(taskId, language, agent, model, toolingProfile, number, agentOptimized, skillId, skillName, mcpServers);
    }

    public String mcpName() {
        return mcpServers.isEmpty() ? null : mcpServers.stream().map(McpServers.Binding::name)
                .collect(java.util.stream.Collectors.joining(" + "));
    }

    public PlannedAttempt(String taskId, LanguageId language, AgentId agent, String model, ToolingProfile toolingProfile,
                          int attemptNumber, boolean agentOptimized, String skillId, String skillName) {
        this(taskId, language, agent, model, toolingProfile, attemptNumber, agentOptimized, skillId, skillName, null);
    }

    public PlannedAttempt(
            String taskId,
            LanguageId language,
            AgentId agent,
            String model,
            ToolingProfile toolingProfile,
            int attemptNumber,
            boolean agentOptimized
    ) {
        this(taskId, language, agent, model, toolingProfile, attemptNumber, agentOptimized, null, null);
    }
}
