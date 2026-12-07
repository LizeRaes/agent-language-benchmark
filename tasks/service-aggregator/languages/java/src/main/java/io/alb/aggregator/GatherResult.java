package io.alb.aggregator;

public final class GatherResult {
    public final String id;
    public final boolean ok;
    public final String value;
    public final String error;
    public final boolean cancelled;

    public GatherResult(String id, boolean ok, String value, String error, boolean cancelled) {
        this.id = id;
        this.ok = ok;
        this.value = value;
        this.error = error;
        this.cancelled = cancelled;
    }
}
