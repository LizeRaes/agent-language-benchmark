package io.github.lizeraes.alb.agent;

public record AgentTestResult(
        String agent,
        boolean ok,
        String outcome,
        String message,
        String output,
        Integer exitCode,
        long durationMs
) {
}
