package io.github.lizeraes.alb.domain;

public record MetricValue(
        String name,
        Double value,
        String unit,
        MetricSource source,
        String explanation
) {
    public static MetricValue of(String name, double value, String unit, MetricSource source) {
        return new MetricValue(name, value, unit, source, null);
    }

    public static MetricValue unavailable(String name, String explanation) {
        return new MetricValue(name, null, null, MetricSource.UNAVAILABLE, explanation);
    }
}
