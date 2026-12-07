package io.github.lizeraes.alb.analysis;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelPriceBookTest {

    @Test
    void pricesClaudeSonnetFromInputAndOutputTokens() {
        double cents = ModelPriceBook.estimateCents(
                "claude-sonnet-4-5-20250929",
                Map.of("tokens.input", 1_000_000.0, "tokens.output", 1_000_000.0)
        ).orElseThrow();
        assertEquals(1200.0, cents, 1e-6);
    }

    @Test
    void unknownModelStaysMissing() {
        assertTrue(ModelPriceBook.estimateCents("no-such-model", Map.of(
                "tokens.input", 1000.0,
                "tokens.output", 100.0
        )).isEmpty());
        assertTrue(ModelPriceBook.estimateCents("no-such-model", "cursor", Map.of(
                "tokens.input", 1000.0,
                "tokens.output", 100.0
        )).isEmpty());
    }

    @Test
    void blankModelUsesAgentFallback() {
        double cents = ModelPriceBook.estimateCents(
                null,
                "codex",
                Map.of("tokens.input", 1_000_000.0)
        ).orElseThrow();
        assertEquals(125.0, cents, 1e-6);
        var blank = ModelPriceBook.breakdown("", "codex", Map.of("tokens.input", 1_000_000.0)).orElseThrow();
        assertTrue(blank.usedFallback());
        assertEquals("gpt-5.1-codex", blank.pricedAs());
    }

    @Test
    void documentedCodexModelsArePriced() {
        var pricing = ModelPriceBook.pricingFor("codex");
        assertEquals("gpt-5.1-codex", pricing.fallbackModel());
        assertTrue(pricing.quotes().stream().anyMatch(q -> q.id().equals("gpt-5.3-codex")));
        assertTrue(pricing.sources().stream().anyMatch(s -> s.url().contains("openai.com")));
    }

    @Test
    void pricesComposer15FromPublishedCursorRates() {
        double cents = ModelPriceBook.estimateCents(
                "composer-1.5",
                Map.of("tokens.input", 1_000_000.0, "tokens.output", 1_000_000.0)
        ).orElseThrow();
        assertEquals(2100.0, cents, 1e-6);
    }

    @Test
    void gemini38FlashUsesListedFlashRates() {
        double cents = ModelPriceBook.estimateCents(
                "gemini-3.8-flash",
                Map.of("tokens.input", 1_000_000.0, "tokens.output", 1_000_000.0)
        ).orElseThrow();
        assertEquals(1050.0, cents, 1e-6);
    }

    @Test
    void totalTokensAloneAreNotPriced() {
        assertTrue(ModelPriceBook.estimateCents("sonnet", Map.of("tokens.total", 10_000.0)).isEmpty());
    }

    @Test
    void missingOutputIsPricedAsZero() {
        double cents = ModelPriceBook.estimateCents(
                "claude-sonnet-4-5-20250929",
                Map.of("tokens.input", 1_000_000.0)
        ).orElseThrow();
        assertEquals(200.0, cents, 1e-6);
    }

    @Test
    void cacheReadsLargerThanInputAreBilledSeparately() {
        double cents = ModelPriceBook.estimateCents(
                "claude-opus-5-5",
                Map.of(
                        "tokens.input", 16.0,
                        "tokens.cached", 147_260.0,
                        "tokens.output", 1_481.0
                )
        ).orElseThrow();
        assertEquals(5.9136, cents, 1e-6);
    }
}
