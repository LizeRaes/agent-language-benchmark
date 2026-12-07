package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.domain.MetricValue;
import io.github.lizeraes.alb.execution.CommandResult;

import java.util.List;

public record AgentExecutionResult(
        CommandResult command,
        List<String> commandLine,
        List<MetricValue> metrics,
        int modelRequests,
        int agentTurns,
        int toolCalls,
        String usageNotes,
        String resolvedModel
) {
}
