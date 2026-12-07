package io.github.lizeraes.alb.execution;

import java.time.Duration;

public record CommandResult(
        int exitCode,
        Duration duration,
        boolean timedOut,
        boolean cancelled
) {
    public boolean succeeded() {
        return !timedOut && !cancelled && exitCode == 0;
    }
}
