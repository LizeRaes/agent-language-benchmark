package io.github.lizeraes.alb.analysis;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpendEstimatorTest {

    @Test
    void pricesKnownModelsAndSkipsMissingTokens() {
        Optional<Double> usd = SpendEstimator.usd("claude-sonnet-4-5-20250929", 1_000_000, 0, 0);
        assertEquals(2.00, usd.orElseThrow(), 1e-6);
        assertTrue(SpendEstimator.usd("claude-sonnet-4-5-20250929", 0, 0, 0).isEmpty());
        Optional<Double> composer = SpendEstimator.usd("composer-1.5", 1_000_000, 0, 0);
        assertEquals(3.50, composer.orElseThrow(), 1e-6);
        Optional<Double> cursor = SpendEstimator.usd(null, "cursor", 1_000_000, 0, 0);
        assertEquals(3.50, cursor.orElseThrow(), 1e-6);
        Optional<Double> codex = SpendEstimator.usd(null, "codex", 1_000_000, 0, 0);
        assertEquals(1.25, codex.orElseThrow(), 1e-6);
        assertTrue(SpendEstimator.usd("mystery-model", "codex", 1_000_000, 0, 0).isEmpty());
    }

    @Test
    void batchSumIgnoresUnpricedRunsInsteadOfCallingThemZero() {
        SpendEstimator.BatchSpend spend = SpendEstimator.fromRunEstimates(List.of(
                Optional.of(1.25),
                Optional.empty(),
                Optional.of(0.50)
        ));
        assertEquals(1.75, spend.estimatedUsd(), 1e-6);
        assertEquals(2, spend.pricedRuns());
        assertEquals(1, spend.unpricedRuns());
    }

    @Test
    void emptyBatchHasNoFakeZeroSpend() {
        SpendEstimator.BatchSpend spend = SpendEstimator.fromRunEstimates(List.of(
                Optional.empty(),
                Optional.empty()
        ));
        assertNull(spend.estimatedUsd());
        assertEquals(0, spend.pricedRuns());
        assertEquals(2, spend.unpricedRuns());
    }
}
