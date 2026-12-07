package io.alb.aggregator;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServiceAggregatorVisibleTest {

    @Test
    void gathersInInputOrder() {
        Backend backend = id -> "ok-" + id;
        ServiceAggregator aggregator = new ServiceAggregator(backend);
        List<GatherResult> results = aggregator.gather(List.of("b", "a"), new GatherOptions(1_000, 4));
        assertEquals(2, results.size());
        assertEquals("b", results.get(0).id);
        assertEquals("ok-b", results.get(0).value);
        assertEquals("a", results.get(1).id);
        assertTrue(results.get(0).ok);
        assertFalse(results.get(0).cancelled);
    }

    @Test
    void backendFailureIsIsolated() {
        Backend backend = id -> {
            if ("bad".equals(id)) {
                throw new RuntimeException("boom");
            }
            return "ok-" + id;
        };
        List<GatherResult> results = new ServiceAggregator(backend)
                .gather(List.of("good", "bad"), new GatherOptions(1_000, 2));
        assertTrue(results.get(0).ok);
        assertFalse(results.get(1).ok);
        assertEquals("good", results.get(0).id);
        assertEquals("bad", results.get(1).id);
    }
}
