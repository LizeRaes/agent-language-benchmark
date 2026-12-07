package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.AgentReadiness;

import java.util.List;

public record AgentStatus(
        AgentId agent,
        String displayName,
        AgentReadiness readiness,
        String executable,
        String version,
        String authMechanism,
        String message,
        String setupInstructions,
        List<String> suggestedModels,
        List<String> bundledTools,
        AgentGuide guide
) {
    public AgentStatus withReadiness(AgentReadiness next, String nextMessage) {
        return new AgentStatus(
                agent,
                displayName,
                next,
                executable,
                version,
                authMechanism,
                nextMessage,
                setupInstructions,
                suggestedModels,
                bundledTools,
                guide
        );
    }
}
