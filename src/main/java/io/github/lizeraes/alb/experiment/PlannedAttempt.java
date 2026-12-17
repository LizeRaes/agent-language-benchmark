package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.McpServers;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.ToolingProfile;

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
        McpServers.Binding mcp
) {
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
