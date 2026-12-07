package io.github.lizeraes.alb.agent;

import java.util.List;

public record AgentGuide(
        List<String> installCommands,
        List<EnvVarHint> envVars,
        String loginCommand,
        String envFileSnippet,
        String notes
) {
    public record EnvVarHint(String name, String note) {
    }
}
