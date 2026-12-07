package io.github.lizeraes.alb.analysis.comparison;

import java.util.List;

public record MetricSpec(
        String id,
        String label,
        String family,
        boolean higherBetter,
        boolean successOnly,
        boolean ratioOk,
        boolean composite,
        List<String> keys
) {
    public static MetricSpec of(
            String id,
            String label,
            String family,
            boolean higherBetter,
            boolean successOnly,
            boolean ratioOk,
            String... keys
    ) {
        return new MetricSpec(id, label, family, higherBetter, successOnly, ratioOk, false, List.of(keys));
    }

    public static MetricSpec composite(
            String id,
            String label,
            String family,
            boolean higherBetter
    ) {
        return new MetricSpec(id, label, family, higherBetter, false, true, true, List.of());
    }
}
