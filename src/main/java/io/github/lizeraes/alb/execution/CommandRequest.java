package io.github.lizeraes.alb.execution;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public record CommandRequest(
        List<String> command,
        Path workingDirectory,
        Map<String, String> extraEnv,
        Duration timeout,
        Path stdoutFile,
        Path stderrFile,
        Consumer<String> stdoutLineConsumer,
        boolean inheritFilteredEnvironment,
        boolean stripSecrets,
        Consumer<Process> processObserver
) {
    public CommandRequest {
        command = List.copyOf(command);
        extraEnv = extraEnv == null ? Map.of() : Map.copyOf(extraEnv);
        if (timeout == null) {
            timeout = Duration.ofMinutes(10);
        }
    }
}
