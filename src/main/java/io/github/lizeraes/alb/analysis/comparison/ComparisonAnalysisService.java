package io.github.lizeraes.alb.analysis.comparison;

import io.github.lizeraes.alb.agent.ModelSnapshot;
import io.github.lizeraes.alb.analysis.ModelPriceBook;
import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.persistence.RunRepository;
import io.github.lizeraes.alb.experiment.ComparisonBuilderService;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Service
public class ComparisonAnalysisService {

    private final RunRepository repository;
    private final ComparisonBuilderService builder;
    private final ComparisonEngine engine = new ComparisonEngine();
    private final DecisionSupport decisions = new DecisionSupport(engine);

    public ComparisonAnalysisService(RunRepository repository, ComparisonBuilderService builder) {
        this.repository = repository;
        this.builder = builder;
    }

    public ComparisonReport analyze(String comparisonId, ComparisonQuery query) {
        repository.findComparison(comparisonId).orElseThrow(() -> new IllegalArgumentException("Unknown comparison"));
        if (query == null) {
            query = new ComparisonQuery();
        }
        List<Map<String, Object>> rows = builder.primaryEvidence(comparisonId,
                repository.listRuns(null, null, null, null, null, null, true, comparisonId));
        backfillSnapshots(rows);
        Map<String, Map<String, Double>> metrics = indexMetrics(repository.allMetrics());
        List<RunObservation> observations = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            observations.addAll(fromRow(row, metrics.getOrDefault(String.valueOf(row.get("id")), Map.of())));
        }
        ComparisonQuery expanded = expandObservedMetrics(query, observations);
        ComparisonReport report = engine.analyze(observations, expanded);
        decisions.attach(observations, expanded, report);
        report.query.put("comparisonId", comparisonId);
        return report;
    }

    public Map<String, Object> catalog() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("methodVersion", ComparisonEngine.METHOD_VERSION);
        body.put("dimensions", List.of(
                map("id", "language", "label", "Language"),
                map("id", "agent", "label", "Agent"),
                map("id", "agent_language", "label", "Agent × language"),
                map("id", "category", "label", "Task type"),
                map("id", "model", "label", "Model"),
                map("id", "task_id", "label", "Benchmark task"),
                map("id", "performance_track", "label", "Performance track")
        ));
        body.put("weighting", List.of(
                map("id", "equal_task", "label", "Equal benchmark-task weight"),
                map("id", "equal_strata", "label", "Equal shared-stratum weight"),
                map("id", "hierarchical", "label", "Equal task type, then equal task"),
                map("id", "custom_category", "label", "Custom task-type workload"),
                map("id", "pooled_observed", "label", "Pooled observed workload")
        ));
        List<Map<String, Object>> metrics = new ArrayList<>();
        for (MetricSpec spec : MetricCatalog.all()) {
            metrics.add(Map.of(
                    "id", spec.id(),
                    "label", spec.label(),
                    "family", spec.family(),
                    "higherBetter", spec.higherBetter(),
                    "successOnly", spec.successOnly(),
                    "composite", spec.composite()
            ));
        }
        body.put("metrics", metrics);
        body.put("suggestedControls", Map.of(
                "language", List.of("agent", "task_id", "performance_track"),
                "agent", List.of("language", "task_id", "performance_track"),
                "agent_language", List.of("task_id", "performance_track"),
                "category", List.of("agent", "language", "performance_track"),
                "model", List.of("agent", "language", "task_id", "performance_track"),
                "task_id", List.of("agent", "language", "performance_track"),
                "performance_track", List.of("agent", "language", "task_id")
        ));
        return body;
    }

    private static ComparisonQuery expandObservedMetrics(ComparisonQuery query, List<RunObservation> observations) {
        ComparisonQuery copy = query.copy();
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (copy.metrics == null || copy.metrics.isEmpty()) {
            for (MetricSpec spec : MetricCatalog.defaults()) {
                ids.add(spec.id());
            }
        } else {
            ids.addAll(copy.metrics);
        }
        for (RunObservation run : observations) {
            for (String name : run.metrics().keySet()) {
                if (name.startsWith("runtime.") || name.startsWith("track.")) {
                    ids.add(name);
                }
            }
        }
        copy.metrics = new ArrayList<>(ids);
        return copy;
    }

    static List<RunObservation> fromRow(Map<String, Object> row, Map<String, Double> metrics) {
        Map<String, Double> values = new LinkedHashMap<>(metrics == null ? Map.of() : metrics);
        ModelPriceBook.estimateCents(firstModel(row), values)
                .ifPresent(cents -> values.putIfAbsent(MetricCatalog.LIST_PRICE_CENTS, cents));
        String runId = String.valueOf(row.get("id"));
        String primaryTrack = performanceTrack(row.get("config_json"));
        List<RunObservation> observations = new ArrayList<>();
        observations.add(observation(row, runId, primaryTrack, slice(values, "")));
        if (!"agent_optimized".equals(primaryTrack) && hasPrefix(values, "track.optimized_runtime.")) {
            observations.add(observation(row, runId + "#optimized_runtime", "optimized_runtime", slice(values, "track.optimized_runtime.")));
        }
        return observations;
    }

    private static RunObservation observation(Map<String, Object> row, String id, String track, Map<String, Double> metrics) {
        RunObservation.Builder builder = RunObservation.builder()
                .id(id)
                .taskId(String.valueOf(row.getOrDefault("task_id", "")))
                .category(String.valueOf(row.getOrDefault("category", "")))
                .language(SkillLabels.variantId(
                        String.valueOf(row.getOrDefault("language", "")),
                        row.get("skill_id") == null ? null : String.valueOf(row.get("skill_id"))
                ))
                .agent(String.valueOf(row.getOrDefault("agent", "")))
                .model(firstModel(row))
                .performanceTrack(track)
                .experimentId(row.get("experiment_id") == null ? null : String.valueOf(row.get("experiment_id")))
                .attemptNumber(asInt(row.get("attempt_number"), 1))
                .status(String.valueOf(row.getOrDefault("status", "")))
                .success(asInteger(row.get("success")))
                .archived(asInt(row.get("archived"), 0) != 0);
        Object created = row.get("created_at");
        if (created != null && !String.valueOf(created).isBlank()) {
            try {
                builder.createdAt(Instant.parse(String.valueOf(created)));
            } catch (Exception ignored) {
                // Keep the default timestamp rather than inventing a parseable substitute.
            }
        }
        for (Map.Entry<String, Double> metric : metrics.entrySet()) {
            builder.metric(metric.getKey(), metric.getValue());
        }
        return builder.build();
    }

    private static boolean hasPrefix(Map<String, Double> metrics, String prefix) {
        return metrics.keySet().stream().anyMatch(name -> name.startsWith(prefix));
    }

    private static Map<String, Double> slice(Map<String, Double> metrics, String prefix) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : metrics.entrySet()) {
            String name = entry.getKey();
            if (prefix.isEmpty()) {
                if (!name.startsWith("track.")) {
                    out.put(name, entry.getValue());
                }
            } else if (name.startsWith(prefix)) {
                out.put(name.substring(prefix.length()), entry.getValue());
            } else if (!name.startsWith("track.") && !name.startsWith("runtime.")) {
                out.put(name, entry.getValue());
            }
        }
        return out;
    }

    private void backfillSnapshots(List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            if (notBlank(row.get("model_snapshot"))) {
                continue;
            }
            String id = String.valueOf(row.get("id"));
            ModelSnapshot.fromEvents(repository.eventsFor(id)).ifPresent(snapshot -> {
                repository.updateRun(id, Map.of("model_snapshot", snapshot));
                row.put("model_snapshot", snapshot);
            });
        }
    }

    private static String performanceTrack(Object configJson) {
        if (configJson == null) {
            return "out_of_the_box";
        }
        String text = String.valueOf(configJson);
        if (text.isBlank() || "null".equals(text)) {
            return "out_of_the_box";
        }
        try {
            tools.jackson.databind.JsonNode node = tools.jackson.databind.json.JsonMapper.builder().build().readTree(text);
            if (node.path("agentOptimized").asBoolean(false)) {
                return "agent_optimized";
            }
            String track = node.path("performanceTrack").asString("");
            if (!track.isBlank()) {
                return track;
            }
        } catch (Exception ignored) {
            if (text.contains("\"agentOptimized\":true") || text.contains("\"agentOptimized\": true")) {
                return "agent_optimized";
            }
        }
        return "out_of_the_box";
    }

    private static String firstModel(Map<String, Object> row) {
        if (notBlank(row.get("model_snapshot"))) {
            return String.valueOf(row.get("model_snapshot"));
        }
        if (notBlank(row.get("model"))) {
            return String.valueOf(row.get("model"));
        }
        return "default";
    }

    private static boolean notBlank(Object value) {
        return value != null && !String.valueOf(value).isBlank() && !"null".equals(String.valueOf(value));
    }

    private static Map<String, Map<String, Double>> indexMetrics(List<Map<String, Object>> rows) {
        Map<String, Map<String, Double>> byRun = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object value = row.get("value");
            if (!(value instanceof Number number)) {
                continue;
            }
            String runId = String.valueOf(row.get("run_id"));
            byRun.computeIfAbsent(runId, ignored -> new LinkedHashMap<>())
                    .put(String.valueOf(row.get("name")), number.doubleValue());
        }
        return byRun;
    }

    private static Map<String, String> map(String k1, String v1, String k2, String v2) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put(k1, v1);
        map.put(k2, v2);
        return map;
    }

    private static int asInt(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return fallback;
    }

    private static Integer asInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return null;
        }
        return null;
    }
}
