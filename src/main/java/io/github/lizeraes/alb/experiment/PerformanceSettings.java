package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.TaskPerformanceSpec;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public record PerformanceSettings(
        boolean enabled,
        List<String> tracks,
        Integer warmupIterations,
        Integer measuredIterations,
        int forks,
        long workloadSize,
        int optimizeBudgetMinutes,
        String runtime
) {
    public static final String OUT_OF_THE_BOX = "out_of_the_box";
    public static final String OPTIMIZED_RUNTIME = "optimized_runtime";
    public static final String AGENT_OPTIMIZED = "agent_optimized";

    public PerformanceSettings {
        if (tracks == null || tracks.isEmpty()) {
            tracks = legacyTracks(runtime);
        } else {
            List<String> clean = new ArrayList<>();
            for (String track : tracks) {
                String id = normalizeTrack(track);
                if (id != null && !clean.contains(id)) {
                    clean.add(id);
                }
            }
            tracks = clean.isEmpty() ? legacyTracks(runtime) : List.copyOf(clean);
        }
        if (forks < 1) {
            forks = 3;
        }
        if (workloadSize < 1) {
            workloadSize = 1_000_000L;
        }
        if (optimizeBudgetMinutes < 1) {
            optimizeBudgetMinutes = 5;
        }
        if (warmupIterations != null && warmupIterations < 0) {
            warmupIterations = 0;
        }
        if (measuredIterations != null && measuredIterations < 1) {
            measuredIterations = 1;
        }
    }

    public static PerformanceSettings defaults() {
        return new PerformanceSettings(true, List.of(OUT_OF_THE_BOX), null, null, 3, 1_000_000L, 5, null);
    }

    public static PerformanceSettings disabled() {
        return new PerformanceSettings(false, List.of(OUT_OF_THE_BOX), null, null, 3, 1_000_000L, 5, null);
    }

    public static PerformanceSettings fromNode(JsonNode node) {
        if (node == null || !node.isObject()) {
            return disabled();
        }
        boolean enabled = !node.path("enabled").isBoolean() || node.path("enabled").asBoolean(true);
        List<String> tracks = new ArrayList<>();
        JsonNode trackNode = node.get("tracks");
        if (trackNode != null && trackNode.isArray()) {
            trackNode.forEach(item -> {
                if (item.isString()) {
                    tracks.add(item.asString());
                }
            });
        } else {
            tracks.addAll(legacyTracks(node.path("runtime").asString("")));
        }
        Integer warmup = node.get("warmupIterations") != null && node.get("warmupIterations").isNumber()
                ? node.path("warmupIterations").asInt()
                : null;
        Integer measured = node.get("measuredIterations") != null && node.get("measuredIterations").isNumber()
                ? node.path("measuredIterations").asInt()
                : null;
        return new PerformanceSettings(
                enabled,
                tracks,
                warmup,
                measured,
                node.path("forks").asInt(3),
                node.path("workloadSize").isNumber() ? node.path("workloadSize").asLong() : 1_000_000L,
                node.path("optimizeBudgetMinutes").asInt(5),
                node.path("runtime").asString(null)
        );
    }

    public boolean includes(String track) {
        return tracks.contains(normalizeTrack(track));
    }

    public List<Boolean> agentPasses() {
        List<Boolean> passes = new ArrayList<>();
        boolean needStandard = includes(OUT_OF_THE_BOX) || includes(OPTIMIZED_RUNTIME) || !includes(AGENT_OPTIMIZED);
        if (needStandard) {
            passes.add(false);
        }
        if (includes(AGENT_OPTIMIZED)) {
            passes.add(true);
        }
        if (passes.isEmpty()) {
            passes.add(false);
        }
        return List.copyOf(passes);
    }

    public List<String> measureTracks(boolean agentOptimizedRun) {
        if (agentOptimizedRun) {
            return List.of(OUT_OF_THE_BOX);
        }
        List<String> measure = new ArrayList<>();
        if (includes(OUT_OF_THE_BOX)) {
            measure.add(OUT_OF_THE_BOX);
        }
        if (includes(OPTIMIZED_RUNTIME)) {
            measure.add(OPTIMIZED_RUNTIME);
        }
        if (measure.isEmpty()) {
            measure.add(OUT_OF_THE_BOX);
        }
        return measure;
    }

    public int warmupFor(TaskPerformanceSpec spec) {
        if (warmupIterations != null) {
            return warmupIterations;
        }
        return spec == null ? 10 : spec.warmupIterations();
    }

    public int measuredFor(TaskPerformanceSpec spec) {
        if (measuredIterations != null) {
            return Math.max(1, measuredIterations);
        }
        return spec == null ? 30 : spec.measuredIterations();
    }

    public Map<String, String> harnessEnv(String track, TaskPerformanceSpec spec, int fork, long seed) {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("ALB_PERF_ENABLED", enabled ? "1" : "0");
        env.put("ALB_PERF_TRACK", track);
        env.put("ALB_PERF_HARNESS", "external");
        env.put("ALB_PERF_WARMUP", String.valueOf(warmupFor(spec)));
        env.put("ALB_PERF_ITERS", String.valueOf(measuredFor(spec)));
        env.put("ALB_PERF_FORKS", String.valueOf(forks));
        env.put("ALB_PERF_FORK", String.valueOf(fork));
        env.put("ALB_PERF_WORKLOAD", String.valueOf(workloadSize));
        env.put("ALB_PERF_SEED", String.valueOf(seed));
        env.put("ALB_PERF_KIND", spec == null ? "generic" : spec.kind());
        env.put("ALB_PERF_CONCURRENCY", String.valueOf(spec == null ? 1 : spec.maxConcurrency()));
        env.put("ALB_PERF_INSTRUMENT", "harness");
        return env;
    }

    private static List<String> legacyTracks(String runtime) {
        String id = runtime == null ? "" : runtime.toLowerCase(Locale.ROOT);
        return switch (id) {
            case "optimized", "optimized_runtime" -> List.of(OPTIMIZED_RUNTIME);
            case "compare" -> List.of(OUT_OF_THE_BOX, OPTIMIZED_RUNTIME);
            case "agent", "agent_optimized" -> List.of(AGENT_OPTIMIZED);
            default -> List.of(OUT_OF_THE_BOX);
        };
    }

    private static String normalizeTrack(String track) {
        if (track == null || track.isBlank()) {
            return null;
        }
        String id = track.toLowerCase(Locale.ROOT).replace('-', '_');
        return switch (id) {
            case "out_of_the_box", "default", "ootb" -> OUT_OF_THE_BOX;
            case "optimized_runtime", "optimized" -> OPTIMIZED_RUNTIME;
            case "agent_optimized", "agent" -> AGENT_OPTIMIZED;
            default -> null;
        };
    }
}
