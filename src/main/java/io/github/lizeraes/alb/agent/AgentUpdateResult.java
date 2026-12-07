package io.github.lizeraes.alb.agent;

public record AgentUpdateResult(
        boolean ok,
        String command,
        String message,
        String output
) {
}
