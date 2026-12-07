package io.github.lizeraes.alb.analysis.comparison;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetricCatalogTest {

    @Test
    void unknownRuntimeMetricIsPerformanceFamilyAndNotInventedAsZero() {
        MetricSpec spec = MetricCatalog.require("runtime.gc_pause_ms");
        assertEquals("performance", spec.family());
        assertTrue(spec.successOnly());
        assertEquals("runtime.gc_pause_ms", spec.keys().get(0));
    }

    @Test
    void optimizedTrackPrefixKeepsItsOwnKey() {
        MetricSpec spec = MetricCatalog.require("track.optimized_runtime.runtime.harness_wall_ms");
        assertEquals("performance", spec.family());
        assertEquals("track.optimized_runtime.runtime.harness_wall_ms", spec.id());
        assertTrue(spec.label().toLowerCase().contains("optimized"));
    }
}
