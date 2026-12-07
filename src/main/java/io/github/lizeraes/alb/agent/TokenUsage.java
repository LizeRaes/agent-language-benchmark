package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.domain.MetricSource;
import io.github.lizeraes.alb.domain.MetricValue;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/**
 * Normalized token accounting across Claude, Codex, Cursor and Gemini.
 *
 * Providers disagree about whether {@code input_tokens} already includes cache
 * reads. This parser keeps a detailed internal breakdown and never treats a
 * missing field as zero.
 *
 * Visualization buckets:
 * <ul>
 *   <li>Input — non-cache-read input, including cache creation/writes</li>
 *   <li>Cache — cached input reads</li>
 *   <li>Output — generated output, including reasoning when it is extra</li>
 * </ul>
 * Residuals such as Gemini {@code total_tokens - input - output} stay
 * unclassified rather than being assumed to be reasoning.
 */
public final class TokenUsage {

    public final long input;
    public final long output;
    public final long cached;
    public final long total;
    public final boolean cumulative;
    public final String fingerprint;

    public final Long uncachedInput;
    public final Long cacheCreation;
    public final Long cacheRead;
    public final Long reasoning;
    public final Long unclassified;
    public final Long reportedTotal;
    public final Long vizInput;
    public final Long vizCache;
    public final Long vizOutput;
    public final boolean cacheTelemetryPresent;
    public final boolean reasoningIncludedInOutput;
    public final String convention;
    public final Map<String, Long> rawFields;

    private TokenUsage(
            long input,
            long output,
            long cached,
            long total,
            boolean cumulative,
            Long uncachedInput,
            Long cacheCreation,
            Long cacheRead,
            Long reasoning,
            Long unclassified,
            Long reportedTotal,
            Long vizInput,
            Long vizCache,
            Long vizOutput,
            boolean cacheTelemetryPresent,
            boolean reasoningIncludedInOutput,
            String convention,
            Map<String, Long> rawFields
    ) {
        this.input = input;
        this.output = output;
        this.cached = cached;
        this.total = total;
        this.cumulative = cumulative;
        this.uncachedInput = uncachedInput;
        this.cacheCreation = cacheCreation;
        this.cacheRead = cacheRead;
        this.reasoning = reasoning;
        this.unclassified = unclassified;
        this.reportedTotal = reportedTotal;
        this.vizInput = vizInput;
        this.vizCache = vizCache;
        this.vizOutput = vizOutput;
        this.cacheTelemetryPresent = cacheTelemetryPresent;
        this.reasoningIncludedInOutput = reasoningIncludedInOutput;
        this.convention = convention;
        this.rawFields = rawFields;
        this.fingerprint = input + "/" + output + "/" + cached + "/" + nz(cacheCreation) + "/" + nz(reasoning);
    }

    public static TokenUsage none() {
        return new TokenUsage(0, 0, 0, 0, false, null, null, null, null, null, null, null, null, null,
                false, false, "none", Map.of());
    }

    public boolean present() {
        return input > 0 || output > 0 || total > 0 || cached > 0
                || nz(vizInput) > 0 || nz(vizCache) > 0 || nz(vizOutput) > 0
                || nz(reportedTotal) > 0;
    }

    public List<MetricValue> toMetrics() {
        List<MetricValue> metrics = new ArrayList<>();
        add(metrics, "tokens.uncached_input", uncachedInput, MetricSource.PROVIDER_REPORTED,
                "Non-cache-read prompt tokens, excluding cache creation.");
        add(metrics, "tokens.cache_creation", cacheCreation, MetricSource.PROVIDER_REPORTED,
                "Tokens written into the provider cache.");
        if (cacheTelemetryPresent) {
            add(metrics, "tokens.cache_read", cacheRead, MetricSource.PROVIDER_REPORTED,
                    "Cached input reads.");
            add(metrics, "tokens.cached", cacheRead, MetricSource.PROVIDER_REPORTED,
                    "Alias of tokens.cache_read.");
        } else {
            metrics.add(MetricValue.unavailable("tokens.cache_read",
                    "This CLI event stream did not report cache-read tokens."));
        }
        if (output > 0) {
            add(metrics, "tokens.output", output, MetricSource.PROVIDER_REPORTED, "Generated output tokens.");
        }
        add(metrics, "tokens.reasoning", reasoning, MetricSource.PROVIDER_REPORTED,
                reasoningIncludedInOutput
                        ? "Reasoning/thinking tokens already included in tokens.output."
                        : "Reasoning tokens reported separately from output.");
        add(metrics, "tokens.unclassified", unclassified, MetricSource.DERIVED,
                "Provider total minus accounted input and output. Not assumed to be reasoning.");
        add(metrics, "tokens.viz.input", vizInput, MetricSource.DERIVED,
                "Non-cache-read input, including cache creation.");
        add(metrics, "tokens.viz.cache", vizCache, MetricSource.DERIVED, "Cached input reads.");
        add(metrics, "tokens.viz.output", vizOutput, MetricSource.DERIVED,
                "Generated output, including extra reasoning when not already counted in output.");
        if (input > 0) {
            add(metrics, "tokens.input", input, MetricSource.PROVIDER_REPORTED,
                    "All tokens fed to the model, including cache reads and cache creation.");
        }
        if (total > 0) {
            add(metrics, "tokens.total", total, MetricSource.DERIVED,
                    "Sum of visualization input, cache, and output. Unclassified residuals are excluded.");
        }
        add(metrics, "tokens.reported_total", reportedTotal, MetricSource.PROVIDER_REPORTED,
                "Provider-reported total_tokens, including any unclassified residual.");
        return metrics;
    }

    private static void add(List<MetricValue> metrics, String name, Long value, MetricSource source, String explanation) {
        if (value == null) {
            return;
        }
        metrics.add(new MetricValue(name, value.doubleValue(), "tokens", source, explanation));
    }

    private static void add(List<MetricValue> metrics, String name, long value, MetricSource source, String explanation) {
        metrics.add(new MetricValue(name, (double) value, "tokens", source, explanation));
    }

    public static TokenUsage parse(String line, JsonMapper mapper) {
        if (line == null) {
            return none();
        }
        String trimmed = line.trim();
        if (!trimmed.startsWith("{") || mapper == null) {
            return none();
        }
        try {
            return parse(mapper.readTree(trimmed));
        } catch (Exception e) {
            return none();
        }
    }

    public static TokenUsage parse(JsonNode node) {
        if (node == null || !node.isObject()) {
            return none();
        }
        JsonNode blob = usageBlob(node);
        if (blob == null) {
            return none();
        }
        Map<String, Long> raw = new LinkedHashMap<>();
        OptionalLong rawInput = firstLong(blob, raw, "input_tokens", "inputTokens", "prompt_tokens", "promptTokenCount");
        OptionalLong outputOpt = firstLong(blob, raw, "output_tokens", "outputTokens", "completion_tokens", "candidatesTokenCount");
        OptionalLong cacheReadOpt = firstLong(blob, raw, "cache_read_input_tokens", "cacheReadInputTokens", "cacheReadTokens");
        OptionalLong cacheCreateOpt = firstLong(blob, raw,
                "cache_creation_input_tokens", "cacheCreationInputTokens",
                "cache_write_input_tokens", "cacheWriteTokens");
        OptionalLong cachedSubset = firstLong(blob, raw, "cached_input_tokens", "cachedTokens", "cached");
        OptionalLong geminiUncached = OptionalLong.empty();
        if (blob.get("cached") != null && blob.get("input") != null && blob.get("input_tokens") != null) {
            geminiUncached = firstLong(blob, raw, "input");
        }
        OptionalLong reasoningOpt = firstLong(blob, raw, "reasoning_output_tokens", "reasoningTokens", "reasoning_tokens");
        JsonNode details = blob.get("output_tokens_details");
        if (reasoningOpt.isEmpty() && details != null && details.isObject()) {
            reasoningOpt = firstLong(details, raw, "thinking_tokens", "reasoning_tokens");
        }
        OptionalLong reportedTotal = firstLong(blob, raw, "total_tokens", "totalTokens", "totalTokenCount");

        boolean cacheTelemetryPresent = cacheReadOpt.isPresent() || cacheCreateOpt.isPresent() || cachedSubset.isPresent();
        boolean split = isSplitConvention(rawInput, cacheReadOpt, cacheCreateOpt, cachedSubset);

        Long uncached;
        Long cacheCreation = cacheCreateOpt.isPresent() ? cacheCreateOpt.getAsLong() : null;
        Long cacheRead = null;
        long allInput;
        String convention;
        if (split) {
            convention = "split";
            uncached = rawInput.isPresent() ? rawInput.getAsLong() : null;
            if (cacheReadOpt.isPresent()) {
                cacheRead = cacheReadOpt.getAsLong();
            } else if (cachedSubset.isPresent()) {
                cacheRead = cachedSubset.getAsLong();
            }
            allInput = nz(uncached) + nz(cacheCreation) + nz(cacheRead);
        } else {
            convention = "inclusive";
            if (cachedSubset.isPresent()) {
                cacheRead = cachedSubset.getAsLong();
            } else if (cacheReadOpt.isPresent()) {
                cacheRead = cacheReadOpt.getAsLong();
            }
            long inclusiveInput = rawInput.orElse(0);
            if (geminiUncached.isPresent()) {
                uncached = geminiUncached.getAsLong();
            } else if (rawInput.isPresent() && cacheRead != null) {
                long withoutRead = Math.max(0, inclusiveInput - cacheRead);
                if (cacheCreation != null && cacheCreation <= withoutRead) {
                    uncached = withoutRead - cacheCreation;
                } else {
                    uncached = withoutRead;
                    if (cacheCreation != null && cacheCreation > withoutRead) {
                        cacheCreation = null;
                    }
                }
            } else {
                uncached = rawInput.isPresent() ? rawInput.getAsLong() : null;
            }
            allInput = rawInput.isPresent() ? rawInput.getAsLong() : (nz(uncached) + nz(cacheCreation) + nz(cacheRead));
        }

        long output = outputOpt.orElse(0);
        Long reasoning = reasoningOpt.isPresent() ? reasoningOpt.getAsLong() : null;
        boolean reasoningInOutput = reasoning != null && output > 0 && reasoning <= output;
        long vizOutputValue = output;
        if (reasoning != null && !reasoningInOutput) {
            vizOutputValue = output + reasoning;
        }

        Long vizInput = (uncached == null && cacheCreation == null) ? null : nz(uncached) + nz(cacheCreation);
        if (!split && rawInput.isPresent() && cacheRead != null) {
            vizInput = Math.max(0, rawInput.getAsLong() - cacheRead);
        }
        Long vizCache = cacheTelemetryPresent ? (cacheRead == null ? null : cacheRead) : null;
        Long vizOutput = outputOpt.isPresent() || (reasoning != null && !reasoningInOutput) ? vizOutputValue : null;

        Long unclassified = null;
        if (reportedTotal.isPresent()) {
            long accounted = allInput + output;
            long residual = reportedTotal.getAsLong() - accounted;
            if (residual > 0) {
                unclassified = residual;
            }
        }

        long total;
        if (vizInput != null || vizCache != null || vizOutput != null) {
            total = nz(vizInput) + nz(vizCache) + nz(vizOutput);
        } else if (reportedTotal.isPresent()) {
            total = reportedTotal.getAsLong();
        } else {
            total = allInput + output;
        }

        String type = node.path("type").asString("");
        boolean cumulative = "result".equals(type)
                || "turn.completed".equals(type)
                || blob.equals(node.get("stats"))
                || blob.equals(node.path("result").get("stats"));
        return new TokenUsage(
                allInput,
                output,
                nz(cacheRead),
                total,
                cumulative,
                uncached,
                cacheCreation,
                cacheRead,
                reasoning,
                unclassified,
                reportedTotal.isPresent() ? reportedTotal.getAsLong() : null,
                vizInput,
                vizCache,
                vizOutput,
                cacheTelemetryPresent,
                reasoningInOutput,
                convention,
                raw
        );
    }

    private static boolean isSplitConvention(
            OptionalLong rawInput,
            OptionalLong cacheRead,
            OptionalLong cacheCreate,
            OptionalLong cachedSubset
    ) {
        if (cachedSubset.isPresent() && rawInput.isPresent() && cachedSubset.getAsLong() <= rawInput.getAsLong()) {
            return false;
        }
        if (cacheRead.isPresent() && rawInput.isPresent() && cacheRead.getAsLong() > rawInput.getAsLong()) {
            return true;
        }
        if (cacheCreate.isPresent() && cachedSubset.isEmpty()) {
            return true;
        }
        return cacheRead.isPresent() && cachedSubset.isEmpty();
    }

    private static JsonNode usageBlob(JsonNode node) {
        if (isUsageObject(node.get("usage"))) {
            return node.get("usage");
        }
        if (isUsageObject(node.path("message").get("usage"))) {
            return node.path("message").get("usage");
        }
        if (isUsageObject(node.get("stats"))) {
            return node.get("stats");
        }
        if (isUsageObject(node.path("result").get("stats"))) {
            return node.path("result").get("stats");
        }
        if (isUsageObject(node.path("result").get("usage"))) {
            return node.path("result").get("usage");
        }
        return null;
    }

    private static boolean isUsageObject(JsonNode node) {
        if (node == null || !node.isObject()) {
            return false;
        }
        return node.get("input_tokens") != null
                || node.get("output_tokens") != null
                || node.get("total_tokens") != null
                || node.get("inputTokens") != null
                || node.get("outputTokens") != null
                || node.get("totalTokens") != null
                || node.get("prompt_tokens") != null
                || node.get("promptTokenCount") != null
                || node.get("cached_input_tokens") != null
                || node.get("cache_read_input_tokens") != null
                || node.get("cacheReadTokens") != null
                || node.get("cacheReadInputTokens") != null;
    }

    private static OptionalLong firstLong(JsonNode node, Map<String, Long> raw, String... names) {
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && value.isNumber()) {
                long n = value.asLong();
                raw.putIfAbsent(name, n);
                return OptionalLong.of(n);
            }
        }
        return OptionalLong.empty();
    }

    static long nz(Long value) {
        return value == null ? 0 : value;
    }
}
