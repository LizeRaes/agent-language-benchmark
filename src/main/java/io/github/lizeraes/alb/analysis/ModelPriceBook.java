package io.github.lizeraes.alb.analysis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Published API list prices in USD per million tokens. Used only for a
 * list-price estimate in cents — not an invoice, and not a subscription bill.
 * Unknown models stay missing instead of borrowing another model's rate.
 * Blank / Auto / default only fall back to that agent's documented default.
 */
public final class ModelPriceBook {

    public static final String TABLE_VERSION = "list-price-2026-12-05";
    public static final String AS_OF = "2026-12-05";

    private ModelPriceBook() {
    }

    public record Rate(
            String table,
            double inputUsdPerMTok,
            double outputUsdPerMTok,
            double cachedUsdPerMTok,
            String source
    ) {
        public double cacheWriteUsdPerMTok() {
            return table != null && table.startsWith("claude") ? inputUsdPerMTok * 1.25 : inputUsdPerMTok;
        }

        public double reasoningUsdPerMTok() {
            return outputUsdPerMTok;
        }
    }

    public record Breakdown(
            Double uncachedInputCents,
            Double cacheCreationCents,
            Double cacheReadCents,
            Double outputCents,
            Double reasoningCents,
            double totalCents,
            String pricedAs,
            boolean usedFallback
    ) {
    }

    public record PriceQuote(
            String id,
            String label,
            boolean defaultFallback,
            double inputUsdPerMTok,
            double cacheWriteUsdPerMTok,
            double cachedUsdPerMTok,
            double outputUsdPerMTok,
            double reasoningUsdPerMTok,
            String sourceUrl
    ) {
    }

    public record PriceSource(
            String label,
            String url
    ) {
    }

    public record AgentPricing(
            String asOf,
            String tableVersion,
            String fallbackModel,
            String notes,
            List<PriceQuote> quotes,
            List<PriceSource> sources
    ) {
        public AgentPricing {
            quotes = quotes == null ? List.of() : List.copyOf(quotes);
            sources = sources == null ? List.of() : List.copyOf(sources);
            fallbackModel = fallbackModel == null ? "" : fallbackModel;
            notes = notes == null ? "" : notes;
        }

        public static AgentPricing empty() {
            return new AgentPricing(AS_OF, TABLE_VERSION, "", "No published list prices for this CLI.", List.of(), List.of());
        }
    }

    public static Optional<Double> estimateCents(String model, Map<String, Double> metrics) {
        return breakdown(model, metrics).map(Breakdown::totalCents);
    }

    public static Optional<Double> estimateCents(String model, String agent, Map<String, Double> metrics) {
        return breakdown(model, agent, metrics).map(Breakdown::totalCents);
    }

    public static Optional<Breakdown> breakdown(String model, Map<String, Double> metrics) {
        return breakdown(model, null, metrics);
    }

    public static Optional<Breakdown> breakdown(String model, String agent, Map<String, Double> metrics) {
        if (metrics == null) {
            return Optional.empty();
        }
        Optional<Rate> direct = rateFor(model);
        boolean usedFallback = false;
        Optional<Rate> rate = direct;
        if (rate.isEmpty() && unspecified(model)) {
            rate = rateFor(fallbackModel(agent));
            usedFallback = rate.isPresent();
        }
        if (rate.isEmpty()) {
            return Optional.empty();
        }
        Rate prices = rate.get();
        Double uncached = first(metrics, "tokens.uncached_input");
        Double create = first(metrics, "tokens.cache_creation");
        Double read = first(metrics, "tokens.cache_read", "tokens.cached");
        Double vizInput = first(metrics, "tokens.viz.input");
        Double input = first(metrics, "tokens.input");
        Double output = first(metrics, "tokens.output");
        Double reasoning = first(metrics, "tokens.reasoning");
        if (uncached == null && create == null && read == null && vizInput == null && input == null && output == null) {
            return Optional.empty();
        }
        double uncachedTokens;
        if (uncached != null) {
            uncachedTokens = Math.max(0, uncached);
        } else if (vizInput != null && create != null) {
            uncachedTokens = Math.max(0, vizInput - Math.max(0, create));
        } else if (vizInput != null) {
            uncachedTokens = Math.max(0, vizInput);
        } else if (input != null && read != null && read <= input) {
            uncachedTokens = Math.max(0, input - read - (create == null ? 0 : Math.min(create, input - read)));
        } else if (input != null) {
            uncachedTokens = Math.max(0, input);
        } else {
            uncachedTokens = 0;
        }
        double createTokens = create == null ? 0 : Math.max(0, create);
        if (uncached == null && vizInput != null && create != null) {
            uncachedTokens = Math.max(0, vizInput - createTokens);
        }
        double readTokens = read == null ? 0 : Math.max(0, read);
        double outputTokens = output == null ? 0 : Math.max(0, output);
        boolean reasoningExtra = reasoning != null && (output == null || reasoning > output);
        double reasoningTokens = reasoningExtra ? Math.max(0, reasoning) : 0;

        Double uncachedCents = (uncached != null || vizInput != null || input != null)
                ? cents(uncachedTokens, prices.inputUsdPerMTok()) : null;
        Double createCents = create == null ? null : cents(createTokens, prices.cacheWriteUsdPerMTok());
        Double readCents = read == null ? null : cents(readTokens, prices.cachedUsdPerMTok());
        Double outputCents = output == null ? null : cents(outputTokens, prices.outputUsdPerMTok());
        Double reasoningCents = reasoningExtra ? cents(reasoningTokens, prices.reasoningUsdPerMTok()) : null;
        double total = nz(uncachedCents) + nz(createCents) + nz(readCents) + nz(outputCents) + nz(reasoningCents);
        String pricedAs = usedFallback
                ? fallbackModel(agent)
                : (unspecified(model) ? prices.table() : model.strip());
        return Optional.of(new Breakdown(
                uncachedCents,
                createCents,
                readCents,
                outputCents,
                reasoningCents,
                total,
                pricedAs,
                usedFallback
        ));
    }

    public static boolean unspecified(String model) {
        if (model == null) {
            return true;
        }
        String text = model.strip();
        if (text.isEmpty() || "null".equalsIgnoreCase(text)) {
            return true;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.equals("auto")
                || lower.equals("default")
                || lower.equals("cli default")
                || lower.equals("unknown");
    }

    public static String fallbackModel(String agent) {
        if (agent == null || agent.isBlank()) {
            return null;
        }
        return switch (agent.strip().toLowerCase(Locale.ROOT)) {
            case "codex" -> "gpt-5.1-codex";
            case "gemini" -> "gemini-3.5-flash";
            case "claude-code" -> "claude-opus-5.5";
            case "cursor" -> "composer-1.5";
            default -> null;
        };
    }

    public static List<String> documentedModels(String agent) {
        return pricingFor(agent).quotes().stream().map(PriceQuote::id).toList();
    }

    public static String listPriceExplanation(Breakdown breakdown) {
        if (breakdown == null) {
            return "API list-price equivalent. Not an invoice or a subscription bill.";
        }
        if (breakdown.usedFallback()) {
            return "API list-price equivalent using " + breakdown.pricedAs()
                    + " because the CLI did not report a resolved model id. Not an invoice or a subscription bill.";
        }
        return "API list-price equivalent using " + breakdown.pricedAs()
                + ". Not an invoice or a subscription bill.";
    }

    public static AgentPricing pricingFor(String agent) {
        if (agent == null || agent.isBlank()) {
            return AgentPricing.empty();
        }
        String id = agent.strip().toLowerCase(Locale.ROOT);
        List<PriceQuote> quotes = quotesFor(id);
        if (quotes.isEmpty()) {
            return AgentPricing.empty();
        }
        Map<String, PriceSource> sources = new LinkedHashMap<>();
        for (PriceQuote quote : quotes) {
            PriceSource source = sourceFor(quote.sourceUrl());
            sources.putIfAbsent(source.label(), source);
        }
        return new AgentPricing(
                AS_OF,
                TABLE_VERSION,
                fallbackModel(id) == null ? "" : fallbackModel(id),
                notesFor(id),
                quotes,
                new ArrayList<>(sources.values())
        );
    }

    private static Double first(Map<String, Double> metrics, String... names) {
        for (String name : names) {
            Double value = metrics.get(name);
            if (value != null && !value.isNaN()) {
                return value;
            }
        }
        return null;
    }

    private static double cents(double tokens, double usdPerMTok) {
        return tokens * usdPerMTok / 1_000_000.0 * 100.0;
    }

    private static double nz(Double value) {
        return value == null ? 0 : value;
    }

    public static Optional<Rate> rateFor(String model) {
        if (model == null || model.isBlank()) {
            return Optional.empty();
        }
        String id = model.toLowerCase(Locale.ROOT);
        if (id.contains("fable") || id.contains("mythos")) {
            return Optional.of(new Rate("claude-fable-5.2", 8.00, 40.00, 0.20,
                    "https://platform.claude.com/docs/en/about-claude/pricing"));
        }
        if (id.contains("opus")) {
            return Optional.of(new Rate("claude-opus-5.5", 4.00, 20.00, 0.20,
                    "https://platform.claude.com/docs/en/about-claude/pricing"));
        }
        if (id.contains("sonnet")) {
            return Optional.of(new Rate("claude-sonnet-5.5", 2.00, 10.00, 0.10,
                    "https://platform.claude.com/docs/en/about-claude/pricing"));
        }
        if (id.contains("haiku")) {
            return Optional.of(new Rate("claude-haiku-5.5-le-100k", 0.10, 0.50, 0.01,
                    "https://platform.claude.com/docs/en/about-claude/pricing"));
        }
        if (id.contains("gpt-5.3-codex") || id.contains("gpt-5-3-codex")) {
            return Optional.of(new Rate("gpt-5.3-codex", 1.75, 14.00, 0.175,
                    "https://developers.openai.com/api/docs/pricing"));
        }
        if (id.contains("gpt-5.1") || id.contains("gpt-5-1") || id.contains("gpt-5.1-codex")) {
            return Optional.of(new Rate("gpt-5.1", 1.25, 10.00, 0.125,
                    "https://developers.openai.com/api/docs/pricing"));
        }
        if (id.contains("codex") && id.contains("gpt-5")) {
            return Optional.of(new Rate("gpt-5.1", 1.25, 10.00, 0.125,
                    "https://developers.openai.com/api/docs/pricing"));
        }
        if (id.equals("gpt-5") || id.startsWith("gpt-5-")) {
            return Optional.of(new Rate("gpt-5", 1.25, 10.00, 0.125,
                    "https://developers.openai.com/api/docs/pricing"));
        }
        if (id.contains("gemini-3.5-flash")) {
            return Optional.of(new Rate("gemini-3.5-flash", 1.50, 9.00, 0.15,
                    "https://ai.google.dev/gemini-api/docs/pricing"));
        }
        if (id.contains("gemini-3") && id.contains("flash")) {
            return Optional.of(new Rate("gemini-3.5-flash", 1.50, 9.00, 0.15,
                    "https://ai.google.dev/gemini-api/docs/pricing"));
        }
        if (id.contains("gemini-3.1-flash-lite")) {
            return Optional.of(new Rate("gemini-3.1-flash-lite", 0.25, 1.50, 0.025,
                    "https://ai.google.dev/gemini-api/docs/pricing"));
        }
        if (id.contains("gemini-2.5-pro")) {
            return Optional.of(new Rate("gemini-2.5-pro-le-200k", 1.25, 10.00, 0.125,
                    "https://ai.google.dev/gemini-api/docs/pricing"));
        }
        if (id.contains("composer-2.5") && (id.contains("fast") || id.contains("flash"))) {
            return Optional.of(new Rate("composer-2.5-fast", 3.00, 15.00, 0.50,
                    "https://cursor.com/docs/models-and-pricing"));
        }
        if (id.contains("composer-2.5")) {
            return Optional.of(new Rate("composer-2.5", 0.50, 2.50, 0.20,
                    "https://cursor.com/docs/models-and-pricing"));
        }
        if (id.contains("composer-1.5") || id.contains("composer 1.5")) {
            return Optional.of(new Rate("composer-1.5", 3.50, 17.50, 0.35,
                    "https://cursor.com/docs/models/cursor-composer-1-5"));
        }
        if (id.contains("composer-1") || id.equals("composer")) {
            return Optional.of(new Rate("composer-1", 1.25, 10.00, 0.125,
                    "https://cursor.com/docs/models/cursor-composer-1-5"));
        }
        if (id.contains("composer")) {
            return Optional.of(new Rate("composer-1.5", 3.50, 17.50, 0.35,
                    "https://cursor.com/docs/models/cursor-composer-1-5"));
        }
        return Optional.empty();
    }

    private static List<PriceQuote> quotesFor(String agent) {
        return switch (agent) {
            case "claude-code" -> List.of(
                    quote("sonnet", "Claude Sonnet alias", false),
                    quote("opus", "Claude Opus alias (CLI default fallback)", true),
                    quote("haiku", "Claude Haiku alias", false),
                    quote("fable", "Claude Fable alias", false)
            );
            case "codex" -> List.of(
                    quote("gpt-5.1-codex", "GPT-5.1 Codex (CLI default fallback)", true),
                    quote("gpt-5.1-codex-max", "GPT-5.1 Codex Max", false),
                    quote("gpt-5.3-codex", "GPT-5.3 Codex", false),
                    quote("gpt-5.1", "GPT-5.1", false),
                    quote("gpt-5", "GPT-5", false)
            );
            case "cursor" -> List.of(
                    quote("composer-2.5", "Composer 2.5", false),
                    quote("composer-2.5-fast", "Composer 2.5 Fast", false),
                    quote("composer-1.5", "Composer 1.5 (CLI default / Auto fallback)", true),
                    quote("composer-1", "Composer 1", false)
            );
            case "gemini" -> List.of(
                    quote("gemini-3.5-flash", "Gemini 3.5 Flash (CLI default fallback)", true),
                    quote("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite", false),
                    quote("gemini-2.5-pro", "Gemini 2.5 Pro", false)
            );
            default -> List.of();
        };
    }

    private static PriceQuote quote(String id, String label, boolean fallback) {
        Rate rate = rateFor(id).orElseThrow(() -> new IllegalStateException("No list price for documented id " + id));
        return new PriceQuote(
                id,
                label,
                fallback,
                rate.inputUsdPerMTok(),
                rate.cacheWriteUsdPerMTok(),
                rate.cachedUsdPerMTok(),
                rate.outputUsdPerMTok(),
                rate.reasoningUsdPerMTok(),
                rate.source()
        );
    }

    private static PriceSource sourceFor(String url) {
        if (url == null) {
            return new PriceSource("Provider pricing", "");
        }
        if (url.contains("claude.com")) {
            return new PriceSource("Anthropic Claude API pricing", url);
        }
        if (url.contains("openai.com")) {
            return new PriceSource("OpenAI API pricing", url);
        }
        if (url.contains("cursor.com")) {
            return new PriceSource("Cursor models and pricing", "https://cursor.com/docs/models-and-pricing");
        }
        if (url.contains("google.dev") || url.contains("gemini")) {
            return new PriceSource("Gemini API pricing", url);
        }
        return new PriceSource("Provider pricing", url);
    }

    private static String notesFor(String agent) {
        return switch (agent) {
            case "codex" -> "Codex CLI has no --list-models. The ids below are documented --model values you can type. "
                    + "Leave the field blank for the CLI default; ALB prices those runs as gpt-5.1-codex until the event log reports a snapshot.";
            case "cursor" -> "Refresh models queries `agent --list-models` (needs Cursor auth). Auto is not a priced id; "
                    + "blank/Auto runs are priced as composer-1.5 until a resolved snapshot is stored.";
            case "claude-code" -> "Claude Code has no --list-models. Aliases (sonnet/opus/haiku/fable) track the current snapshot of that family. Full ids can be typed.";
            case "gemini" -> "Refresh models queries `gemini --list-models`. Auto is not priced; blank/Auto runs are priced as gemini-3.5-flash until a resolved snapshot is stored.";
            default -> "Published API list prices used for an estimate. Not an invoice or a subscription bill.";
        };
    }
}
