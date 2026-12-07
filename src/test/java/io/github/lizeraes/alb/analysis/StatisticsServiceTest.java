package io.github.lizeraes.alb.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatisticsServiceTest {

    private final StatisticsService statistics = new StatisticsService();

    @Test
    void medianAndSuccessRate() {
        Map<String, Object> summary = statistics.summarize(List.of(1.0, 3.0, 2.0));
        assertEquals(2.0, (Double) summary.get("median"), 1e-9);
        Map<String, Object> rate = statistics.successRate(1, 2);
        assertEquals(0.5, (Double) rate.get("rate"), 1e-9);
        assertNotNull(rate.get("wilson95"));
        assertTrue((Boolean) rate.get("exploratory"));
    }
}
