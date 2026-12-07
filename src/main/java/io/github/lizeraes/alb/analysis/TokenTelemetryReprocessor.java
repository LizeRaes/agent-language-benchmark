package io.github.lizeraes.alb.analysis;

import io.github.lizeraes.alb.agent.TokenUsage;
import io.github.lizeraes.alb.artifact.ArtifactStore;
import io.github.lizeraes.alb.domain.MetricSource;
import io.github.lizeraes.alb.domain.MetricValue;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Re-reads stored CLI event logs and rewrites token/cost metrics without
 * rerunning agents. Raw usage blobs are copied into {@code token-accounting.json}.
 */
@Service
public class TokenTelemetryReprocessor {

    private final RunRepository repository;
    private final ArtifactStore artifacts;
    private final JsonMapper jsonMapper;

    public TokenTelemetryReprocessor(RunRepository repository, ArtifactStore artifacts, JsonMapper jsonMapper) {
        this.repository = repository;
        this.artifacts = artifacts;
        this.jsonMapper = jsonMapper;
    }

    public Map<String, Object> reprocessAll() {
        List<Map<String, Object>> runs = repository.listRuns(null, null, null, null, null, null, true, null);
        int updated = 0;
        int skipped = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> run : runs) {
            Map<String, Object> row = reprocess(String.valueOf(run.get("id")));
            rows.add(row);
            if (Boolean.TRUE.equals(row.get("updated"))) {
                updated++;
            } else {
                skipped++;
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("runs", runs.size());
        summary.put("updated", updated);
        summary.put("skipped", skipped);
        summary.put("details", rows);
        return summary;
    }

    public Map<String, Object> reprocess(String runId) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("runId", runId);
        Path events = artifacts.runDir(runId).resolve("agent-events.jsonl");
        if (!Files.isRegularFile(events)) {
            report.put("updated", false);
            report.put("reason", "no agent-events.jsonl");
            return report;
        }
        TokenUsage usage = fold(events);
        if (usage == null || !usage.present()) {
            report.put("updated", false);
            report.put("reason", "no usage objects in event log");
            return report;
        }
        Map<String, Object> run = repository.findRun(runId).orElse(Map.of());
        String model = firstNonBlank(run.get("model_snapshot"), run.get("model"));
        String agent = run.get("agent") == null ? null : String.valueOf(run.get("agent"));
        List<MetricValue> next = new ArrayList<>();
        for (Map<String, Object> existing : repository.metricsFor(runId)) {
            String name = String.valueOf(existing.get("name"));
            if (name.startsWith("tokens.") || name.startsWith("cost.list_price") || name.startsWith("cost.uncached")
                    || name.startsWith("cost.cache_") || name.startsWith("cost.output") || name.startsWith("cost.reasoning")
                    || name.equals("cost.api_equivalent_usd") || name.equals("cost.subscription_usd")) {
                continue;
            }
            Object raw = existing.get("value");
            Double value = raw instanceof Number number ? number.doubleValue() : null;
            next.add(new MetricValue(
                    name,
                    value,
                    existing.get("unit") == null ? null : String.valueOf(existing.get("unit")),
                    MetricSource.fromId(String.valueOf(existing.get("source"))),
                    existing.get("explanation") == null ? null : String.valueOf(existing.get("explanation"))
            ));
        }
        next.addAll(usage.toMetrics());
        Map<String, Double> metricMap = new LinkedHashMap<>();
        for (MetricValue metric : next) {
            if (metric.value() != null) {
                metricMap.put(metric.name(), metric.value());
            }
        }
        ModelPriceBook.breakdown(model, agent, metricMap).ifPresent(breakdown -> {
            next.add(new MetricValue("cost.list_price_cents", breakdown.totalCents(), "cents",
                    MetricSource.ESTIMATED, ModelPriceBook.listPriceExplanation(breakdown)));
            next.add(new MetricValue("cost.api_equivalent_usd", breakdown.totalCents() / 100.0, "USD",
                    MetricSource.ESTIMATED, "API list-price equivalent in USD."));
            addCost(next, "cost.uncached_input_cents", breakdown.uncachedInputCents(), "Uncached input at published input rate.");
            addCost(next, "cost.cache_creation_cents", breakdown.cacheCreationCents(), "Cache writes at published cache-write rate.");
            addCost(next, "cost.cache_read_cents", breakdown.cacheReadCents(), "Cache reads at published cache-read rate.");
            addCost(next, "cost.output_cents", breakdown.outputCents(), "Output at published output rate.");
            addCost(next, "cost.reasoning_cents", breakdown.reasoningCents(), "Extra reasoning tokens at published reasoning rate.");
        });
        next.add(MetricValue.unavailable(
                "cost.subscription_usd",
                "Actual subscription expenditure is not billed per run and is not estimated here."
        ));
        repository.replaceMetrics(runId, next);
        try {
            artifacts.writeText(runId, "token-accounting.json", jsonMapper.writeValueAsString(audit(usage, model)));
        } catch (Exception ignored) {
            // audit file is best-effort
        }
        report.put("updated", true);
        report.put("convention", usage.convention);
        report.put("cacheTelemetryPresent", usage.cacheTelemetryPresent);
        report.put("input", usage.input);
        report.put("cacheRead", usage.cacheRead);
        report.put("output", usage.output);
        report.put("unclassified", usage.unclassified);
        report.put("vizInput", usage.vizInput);
        report.put("vizCache", usage.vizCache);
        report.put("vizOutput", usage.vizOutput);
        report.put("previousWouldHaveDroppedCache", !usage.rawFields.containsKey("cache_read_input_tokens")
                && usage.rawFields.containsKey("cacheReadTokens"));
        return report;
    }

    private TokenUsage fold(Path events) {
        TokenUsage best = TokenUsage.none();
        try {
            for (String line : Files.readAllLines(events)) {
                TokenUsage usage = TokenUsage.parse(line, jsonMapper);
                if (!usage.present()) {
                    continue;
                }
                if (usage.cumulative) {
                    best = usage;
                } else if (!best.cumulative) {
                    best = usage;
                }
            }
        } catch (Exception e) {
            return best;
        }
        return best;
    }

    private Map<String, Object> audit(TokenUsage usage, String model) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("convention", usage.convention);
        body.put("cacheTelemetryPresent", usage.cacheTelemetryPresent);
        body.put("reasoningIncludedInOutput", usage.reasoningIncludedInOutput);
        body.put("rawFields", usage.rawFields);
        Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("uncachedInput", usage.uncachedInput);
        normalized.put("cacheCreation", usage.cacheCreation);
        normalized.put("cacheRead", usage.cacheRead);
        normalized.put("output", usage.output);
        normalized.put("reasoning", usage.reasoning);
        normalized.put("unclassified", usage.unclassified);
        normalized.put("reportedTotal", usage.reportedTotal);
        normalized.put("vizInput", usage.vizInput);
        normalized.put("vizCache", usage.vizCache);
        normalized.put("vizOutput", usage.vizOutput);
        normalized.put("allInputIncludingCache", usage.input);
        normalized.put("totalExcludingUnclassified", usage.total);
        body.put("normalized", normalized);
        return body;
    }

    private static void addCost(List<MetricValue> metrics, String name, Double cents, String explanation) {
        if (cents == null) {
            return;
        }
        metrics.add(new MetricValue(name, cents, "cents", MetricSource.ESTIMATED, explanation));
    }

    private static String firstNonBlank(Object... values) {
        for (Object value : values) {
            if (value == null) {
                continue;
            }
            String text = String.valueOf(value).strip();
            if (!text.isBlank() && !ModelPriceBook.unspecified(text)) {
                return text;
            }
        }
        return null;
    }
}
