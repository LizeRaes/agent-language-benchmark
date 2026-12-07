package io.github.lizeraes.alb.agent;

import java.util.List;

public record AgentModelDiscovery(
        List<String> models,
        String command,
        String note,
        String output
) {
    public AgentModelDiscovery {
        models = models == null ? List.of() : List.copyOf(models);
        command = command == null ? "" : command;
        note = note == null ? "" : note;
        output = output == null ? "" : output;
    }
}
