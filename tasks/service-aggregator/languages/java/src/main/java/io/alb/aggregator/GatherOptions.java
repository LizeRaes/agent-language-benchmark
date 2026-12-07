package io.alb.aggregator;

public final class GatherOptions {
    public final long timeoutMs;
    public final int maxConcurrency;

    public GatherOptions(long timeoutMs, int maxConcurrency) {
        this.timeoutMs = timeoutMs;
        this.maxConcurrency = maxConcurrency;
    }
}
