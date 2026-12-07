package io.alb.aggregator;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServiceAggregatorHiddenTest {

    @Test
    void rejectsNonPositiveOptions() {
        ServiceAggregator aggregator = new ServiceAggregator(id -> "x");
        assertThrows(RuntimeException.class, () -> aggregator.gather(List.of("a"), new GatherOptions(0, 1)));
        assertThrows(RuntimeException.class, () -> aggregator.gather(List.of("a"), new GatherOptions(10, 0)));
    }

    @Test
    void emptyIdsReturnsEmpty() {
        List<GatherResult> results = new ServiceAggregator(id -> "x").gather(List.of(), new GatherOptions(100, 1));
        assertTrue(results.isEmpty());
    }

    @Test
    void duplicateIdsAreFetchedSeparately() {
        AtomicInteger calls = new AtomicInteger();
        Backend backend = id -> {
            calls.incrementAndGet();
            return "v";
        };
        List<GatherResult> results = new ServiceAggregator(backend).gather(List.of("a", "a"), new GatherOptions(1_000, 2));
        assertEquals(2, results.size());
        assertEquals(2, calls.get());
    }

    @Test
    void timeoutReturnsWithoutWaitingForSlowCalls() {
        TrackingBackend backend = new TrackingBackend(400, id -> "ok");
        long start = System.nanoTime();
        List<GatherResult> results = new ServiceAggregator(backend)
                .gather(List.of("a", "b", "c", "d"), new GatherOptions(80, 4));
        long elapsed = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(4, results.size());
        assertTrue(elapsed < 250, "gather waited " + elapsed + "ms");
        assertTrue(results.stream().anyMatch(result -> result.cancelled));
        for (GatherResult result : results) {
            if (result.cancelled) {
                assertFalse(result.ok);
            }
        }
    }

    @Test
    void neverExceedsMaxConcurrency() throws InterruptedException {
        TrackingBackend backend = new TrackingBackend(40, id -> "ok");
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            ids.add("s" + i);
        }
        new ServiceAggregator(backend).gather(ids, new GatherOptions(5_000, 2));
        assertTrue(backend.peak.get() <= 2, "peak in-flight " + backend.peak.get());
        assertEquals(0, backend.inFlight.get());
    }

    private static final class TrackingBackend implements Backend {
        private final long sleepMs;
        private final java.util.function.Function<String, String> values;
        final AtomicInteger inFlight = new AtomicInteger();
        final AtomicInteger peak = new AtomicInteger();

        TrackingBackend(long sleepMs, java.util.function.Function<String, String> values) {
            this.sleepMs = sleepMs;
            this.values = values;
        }

        @Override
        public String fetch(String serviceId) throws Exception {
            int now = inFlight.incrementAndGet();
            peak.accumulateAndGet(now, Math::max);
            try {
                Thread.sleep(sleepMs);
                return values.apply(serviceId);
            } finally {
                inFlight.decrementAndGet();
            }
        }
    }
}
