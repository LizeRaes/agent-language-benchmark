package io.alb.csv;

import java.util.List;
import java.util.Objects;

public class CsvStats {
    private final List<Double> values;

    public CsvStats(List<Double> values) {
        this.values = List.copyOf(Objects.requireNonNull(values));
    }

    public int count() {
        requireNonEmpty();
        return values.size();
    }

    public double min() {
        requireNonEmpty();
        return values.stream().mapToDouble(Double::doubleValue).min().orElseThrow();
    }

    public double max() {
        requireNonEmpty();
        return values.stream().mapToDouble(Double::doubleValue).max().orElseThrow();
    }

    public double mean() {
        requireNonEmpty();
        return values.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
    }

    public double median() {
        throw new UnsupportedOperationException("implement median");
    }

    public double sampleStdev() {
        throw new UnsupportedOperationException("implement sampleStdev");
    }

    private void requireNonEmpty() {
        if (values.isEmpty()) {
            throw new IllegalArgumentException("empty column");
        }
    }
}
