package io.github.lizeraes.alb.eval;

import io.github.lizeraes.alb.domain.MetricSource;
import io.github.lizeraes.alb.domain.MetricValue;
import io.github.lizeraes.alb.experiment.PerformanceSettings;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PerformanceParser {

    private PerformanceParser() {
    }

    public static List<MetricValue> parse(Path stdout, JsonMapper jsonMapper) {
        List<MetricValue> metrics = new ArrayList<>();
        try {
            if (stdout == null || !Files.isRegularFile(stdout) || jsonMapper == null) {
                return metrics;
            }
            List<JsonNode> nodes = objects(Files.readString(stdout), jsonMapper);
            if (nodes.isEmpty()) {
                return metrics;
            }
            Map<String, List<JsonNode>> byTrack = new LinkedHashMap<>();
            for (JsonNode node : nodes) {
                String track = trackOf(node);
                byTrack.computeIfAbsent(track, key -> new ArrayList<>()).add(node);
            }
            for (Map.Entry<String, List<JsonNode>> entry : byTrack.entrySet()) {
                addAggregated(metrics, entry.getValue(), prefixFor(entry.getKey()));
            }
        } catch (Exception ignored) {
            return metrics;
        }
        return metrics;
    }

    static String trackOf(JsonNode node) {
        String track = node.path("track").asString("");
        if (!track.isBlank()) {
            return normalize(track);
        }
        String runtime = node.path("runtime").asString("default");
        if ("optimized".equalsIgnoreCase(runtime) || "optimized_runtime".equalsIgnoreCase(runtime)) {
            return PerformanceSettings.OPTIMIZED_RUNTIME;
        }
        if ("agent".equalsIgnoreCase(runtime) || "agent_optimized".equalsIgnoreCase(runtime)) {
            return PerformanceSettings.AGENT_OPTIMIZED;
        }
        return PerformanceSettings.OUT_OF_THE_BOX;
    }

    static String prefixFor(String track) {
        String id = normalize(track);
        if (PerformanceSettings.OPTIMIZED_RUNTIME.equals(id)) {
            return "track.optimized_runtime.";
        }
        if (PerformanceSettings.AGENT_OPTIMIZED.equals(id)) {
            return "track.agent_optimized.";
        }
        return "";
    }

    private static String normalize(String track) {
        if (track == null || track.isBlank()) {
            return PerformanceSettings.OUT_OF_THE_BOX;
        }
        String id = track.toLowerCase().replace('-', '_');
        return switch (id) {
            case "optimized", "optimized_runtime" -> PerformanceSettings.OPTIMIZED_RUNTIME;
            case "agent", "agent_optimized" -> PerformanceSettings.AGENT_OPTIMIZED;
            default -> PerformanceSettings.OUT_OF_THE_BOX;
        };
    }

    private static void addAggregated(List<MetricValue> metrics, List<JsonNode> nodes, String prefix) {
        add(metrics, nodes, "wall_ms", prefix + "runtime.harness_wall_ms", "ms", Agg.MEDIAN);
        add(metrics, nodes, "peak_rss_bytes", prefix + "runtime.harness_peak_rss_bytes", "bytes", Agg.MAX);
        add(metrics, nodes, "startup_ms", prefix + "runtime.startup_ms", "ms", Agg.MEDIAN);
        add(metrics, nodes, "cold_start_ms", prefix + "runtime.cold_start_ms", "ms", Agg.MEDIAN);
        add(metrics, nodes, "warm_latency_ms", prefix + "runtime.warm_latency_ms", "ms", Agg.MEDIAN);
        add(metrics, nodes, "p50_ms", prefix + "runtime.p50_ms", "ms", Agg.MEDIAN);
        add(metrics, nodes, "p95_ms", prefix + "runtime.p95_ms", "ms", Agg.MEDIAN);
        add(metrics, nodes, "p99_ms", prefix + "runtime.p99_ms", "ms", Agg.MEDIAN);
        add(metrics, nodes, "throughput_ops", prefix + "runtime.throughput_ops", "ops/s", Agg.MEAN);
        add(metrics, nodes, "peak_memory_bytes", prefix + "runtime.peak_memory_bytes", "bytes", Agg.MAX);
        add(metrics, nodes, "cpu_time_ms", prefix + "runtime.cpu_time_ms", "ms", Agg.MEAN);
        add(metrics, nodes, "execution_ms", prefix + "runtime.execution_ms", "ms", Agg.MEAN);
        add(metrics, nodes, "cancelled_ok", prefix + "runtime.cancelled_ok", "bool", Agg.MIN);
        add(metrics, nodes, "correct", prefix + "runtime.correct", "bool", Agg.MIN);
    }

    private static void add(List<MetricValue> metrics, List<JsonNode> nodes, String field, String name, String unit, Agg agg) {
        List<Double> values = new ArrayList<>();
        for (JsonNode node : nodes) {
            JsonNode value = node.get(field);
            if (value != null && value.isNumber()) {
                values.add(value.asDouble());
            } else if (value != null && value.isBoolean()) {
                values.add(value.asBoolean() ? 1.0 : 0.0);
            }
        }
        if (values.isEmpty()) {
            return;
        }
        Collections.sort(values);
        double result = switch (agg) {
            case MEDIAN -> values.get(values.size() / 2);
            case MEAN -> values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            case MAX -> values.get(values.size() - 1);
            case MIN -> values.get(0);
        };
        metrics.add(new MetricValue(name, result, unit, MetricSource.MEASURED, "n=" + values.size()));
    }

    private static List<JsonNode> objects(String text, JsonMapper jsonMapper) {
        List<JsonNode> nodes = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return nodes;
        }
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
                continue;
            }
            try {
                JsonNode node = jsonMapper.readTree(trimmed);
                if (node != null && node.isObject()) {
                    nodes.add(node);
                }
            } catch (Exception ignored) {
                // skip non-JSON progress lines
            }
        }
        if (!nodes.isEmpty()) {
            return nodes;
        }
        int start = text.lastIndexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return nodes;
        }
        try {
            JsonNode node = jsonMapper.readTree(text.substring(start, end + 1));
            if (node != null && node.isObject()) {
                nodes.add(node);
            }
        } catch (Exception ignored) {
            return nodes;
        }
        return nodes;
    }

    private enum Agg { MEDIAN, MEAN, MAX, MIN }
}
