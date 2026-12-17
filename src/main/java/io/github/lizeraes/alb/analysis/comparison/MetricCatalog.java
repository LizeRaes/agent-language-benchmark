package io.github.lizeraes.alb.analysis.comparison;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MetricCatalog {

    public static final String SUCCESS_RATE = "success_rate";
    public static final String TEST_PASS_RATE = "tests.pass_rate";
    public static final String BUILD_SUCCESS = "build.success";
    public static final String TOKENS = "tokens.total";
    public static final String TOKENS_INPUT = "tokens.input";
    public static final String TOKENS_OUTPUT = "tokens.output";
    public static final String TOKENS_VIZ_INPUT = "tokens.viz.input";
    public static final String TOKENS_VIZ_CACHE = "tokens.viz.cache";
    public static final String TOKENS_VIZ_OUTPUT = "tokens.viz.output";
    public static final String TOKENS_UNCLASSIFIED = "tokens.unclassified";
    public static final String TOKENS_UNCACHED = "tokens.uncached_input";
    public static final String TOKENS_CACHE_CREATE = "tokens.cache_creation";
    public static final String TOKENS_CACHE_READ = "tokens.cache_read";
    public static final String TOKENS_REASONING = "tokens.reasoning";
    public static final String SKILL_ACCESSES = "skill.observed_accesses";
    public static final String TIME_MS = "agent.wall_clock_ms";
    public static final String COST = "cost.provider_reported_usd";
    public static final String LIST_PRICE_CENTS = "cost.list_price_cents";
    public static final String COST_API_EQUIVALENT = "cost.api_equivalent_usd";
    public static final String COST_UNCACHED_CENTS = "cost.uncached_input_cents";
    public static final String COST_CACHE_CREATE_CENTS = "cost.cache_creation_cents";
    public static final String COST_CACHE_READ_CENTS = "cost.cache_read_cents";
    public static final String COST_OUTPUT_CENTS = "cost.output_cents";
    public static final String COST_REASONING_CENTS = "cost.reasoning_cents";
    public static final String TURNS = "agent.turns";
    public static final String TOOL_CALLS = "agent.tool_calls";
    public static final String LINES_CHANGED = "code.lines_changed";
    public static final String LINES_ADDED = "code.lines_added";
    public static final String LINES_REMOVED = "code.lines_removed";
    public static final String FILES_CHANGED = "code.files_changed";
    public static final String RUNTIME_P50 = "runtime.p50_ms";
    public static final String RUNTIME_P95 = "runtime.p95_ms";
    public static final String RUNTIME_P99 = "runtime.p99_ms";
    public static final String HARNESS_WALL = "runtime.harness_wall_ms";
    public static final String HARNESS_RSS = "runtime.harness_peak_rss_bytes";
    public static final String MEMORY = "runtime.peak_memory_bytes";
    public static final String THROUGHPUT = "runtime.throughput_ops";
    public static final String STARTUP = "runtime.startup_ms";
    public static final String COLD_START = "runtime.cold_start_ms";
    public static final String WARM_LATENCY = "runtime.warm_latency_ms";
    public static final String CPU_TIME = "runtime.cpu_time_ms";
    public static final String EXECUTION = "runtime.execution_ms";
    public static final String COST_PER_SUCCESS = "cost_per_success";
    public static final String TOKENS_PER_SUCCESS = "tokens_per_success";
    public static final String TIME_PER_SUCCESS = "time_per_success";

    private static final Map<String, MetricSpec> ALL = new LinkedHashMap<>();

    static {
        add(MetricSpec.of(SUCCESS_RATE, "Implementation success rate", "effectiveness", true, false, false));
        add(MetricSpec.of(TEST_PASS_RATE, "Tests passed %", "effectiveness", true, false, false, "tests.pass_rate"));
        add(MetricSpec.of(BUILD_SUCCESS, "Build success", "effectiveness", true, false, false, "build.success"));
        add(MetricSpec.of(TOKENS, "Development tokens", "efficiency", false, false, true, "tokens.total"));
        add(MetricSpec.of(TOKENS_INPUT, "Input tokens", "efficiency", false, false, true, "tokens.input"));
        add(MetricSpec.of(TOKENS_OUTPUT, "Output tokens", "efficiency", false, false, true, "tokens.output"));
        add(MetricSpec.of(TOKENS_VIZ_INPUT, "Input tokens (excl. cache reads)", "efficiency", false, false, true, "tokens.viz.input"));
        add(MetricSpec.of(TOKENS_VIZ_CACHE, "Cache-read tokens", "efficiency", false, false, true, "tokens.viz.cache", "tokens.cache_read", "tokens.cached"));
        add(MetricSpec.of(TOKENS_VIZ_OUTPUT, "Output tokens (incl. reasoning)", "efficiency", false, false, true, "tokens.viz.output", "tokens.output"));
        add(MetricSpec.of(TOKENS_UNCLASSIFIED, "Unclassified tokens", "efficiency", false, false, true, "tokens.unclassified"));
        add(MetricSpec.of(TOKENS_UNCACHED, "Uncached input tokens", "efficiency", false, false, true, "tokens.uncached_input"));
        add(MetricSpec.of(TOKENS_CACHE_CREATE, "Cache-write tokens", "efficiency", false, false, true, "tokens.cache_creation"));
        add(MetricSpec.of(TOKENS_CACHE_READ, "Cache-read tokens (raw)", "efficiency", false, false, true, "tokens.cache_read", "tokens.cached"));
        add(MetricSpec.of(TOKENS_REASONING, "Reasoning tokens", "efficiency", false, false, true, "tokens.reasoning"));
        add(MetricSpec.of(SKILL_ACCESSES, "Observed skill actions", "efficiency", true, false, true, SKILL_ACCESSES));
        add(MetricSpec.of(TIME_MS, "Development time", "efficiency", false, false, true, "agent.wall_clock_ms"));
        add(MetricSpec.of(COST, "Reported development cost", "efficiency", false, false, true, "cost.provider_reported_usd"));
        add(MetricSpec.of(LIST_PRICE_CENTS, "List-price cost", "efficiency", false, false, true, "cost.list_price_cents"));
        add(MetricSpec.of(COST_API_EQUIVALENT, "API-equivalent cost", "efficiency", false, false, true, "cost.api_equivalent_usd"));
        add(MetricSpec.of(COST_UNCACHED_CENTS, "Uncached input cost", "efficiency", false, false, true, "cost.uncached_input_cents"));
        add(MetricSpec.of(COST_CACHE_CREATE_CENTS, "Cache-write cost", "efficiency", false, false, true, "cost.cache_creation_cents"));
        add(MetricSpec.of(COST_CACHE_READ_CENTS, "Cache-read cost", "efficiency", false, false, true, "cost.cache_read_cents"));
        add(MetricSpec.of(COST_OUTPUT_CENTS, "Output cost", "efficiency", false, false, true, "cost.output_cents"));
        add(MetricSpec.of(COST_REASONING_CENTS, "Reasoning cost", "efficiency", false, false, true, "cost.reasoning_cents"));
        add(MetricSpec.of(TURNS, "Agent turns", "efficiency", false, false, true, "agent.turns"));
        add(MetricSpec.of(TOOL_CALLS, "Tool calls", "efficiency", false, false, true, "agent.tool_calls"));
        add(MetricSpec.of(LINES_CHANGED, "Lines changed", "change", false, false, true, "code.lines_changed"));
        add(MetricSpec.of(LINES_ADDED, "Lines added", "change", false, false, true, "code.lines_added"));
        add(MetricSpec.of(LINES_REMOVED, "Lines deleted", "change", false, false, true, "code.lines_removed"));
        add(MetricSpec.of(FILES_CHANGED, "Files changed", "change", false, false, true, "code.files_changed"));
        add(MetricSpec.of(HARNESS_WALL, "Harness wall time", "performance", false, true, true, "runtime.harness_wall_ms"));
        add(MetricSpec.of(HARNESS_RSS, "Harness peak RSS", "performance", false, true, true, "runtime.harness_peak_rss_bytes"));
        add(MetricSpec.of(RUNTIME_P50, "Worker p50", "performance", false, true, true, "runtime.p50_ms"));
        add(MetricSpec.of(RUNTIME_P95, "Worker p95", "performance", false, true, true, "runtime.p95_ms"));
        add(MetricSpec.of(RUNTIME_P99, "Worker p99", "performance", false, true, true, "runtime.p99_ms"));
        add(MetricSpec.of(MEMORY, "Worker peak memory", "performance", false, true, true, "runtime.peak_memory_bytes"));
        add(MetricSpec.of(THROUGHPUT, "Worker throughput", "performance", true, true, true, "runtime.throughput_ops"));
        add(MetricSpec.of(STARTUP, "Startup time", "performance", false, true, true, "runtime.startup_ms"));
        add(MetricSpec.of(COLD_START, "Cold start", "performance", false, true, true, "runtime.cold_start_ms"));
        add(MetricSpec.of(WARM_LATENCY, "Warm latency", "performance", false, true, true, "runtime.warm_latency_ms"));
        add(MetricSpec.of(CPU_TIME, "CPU time", "performance", false, true, true, "runtime.cpu_time_ms"));
        add(MetricSpec.of(EXECUTION, "Execution time", "performance", false, true, true, "runtime.execution_ms"));
        add(MetricSpec.composite(COST_PER_SUCCESS, "Cost per observed success", "efficiency", false));
        add(MetricSpec.composite(TOKENS_PER_SUCCESS, "Tokens per observed success", "efficiency", false));
        add(MetricSpec.composite(TIME_PER_SUCCESS, "Time per observed success", "efficiency", false));
    }

    private MetricCatalog() {
    }

    private static void add(MetricSpec spec) {
        ALL.put(spec.id(), spec);
    }

    public static MetricSpec require(String id) {
        MetricSpec spec = ALL.get(id);
        if (spec != null) {
            return spec;
        }
        if (id != null && (id.startsWith("runtime.") || id.startsWith("track."))) {
            return inferredRuntime(id);
        }
        throw new IllegalArgumentException("Unknown metric: " + id);
    }

    public static List<MetricSpec> defaults() {
        return List.of(
                require(SUCCESS_RATE),
                require(TOKENS),
                require(TOKENS_VIZ_INPUT),
                require(TOKENS_VIZ_CACHE),
                require(TOKENS_VIZ_OUTPUT),
                require(TOKENS_UNCLASSIFIED),
                require(TOKENS_UNCACHED),
                require(TOKENS_CACHE_CREATE),
                require(TOKENS_CACHE_READ),
                require(TOKENS_REASONING),
                require(TIME_MS),
                require(SKILL_ACCESSES),
                require(TURNS),
                require(TOOL_CALLS),
                require(LIST_PRICE_CENTS),
                require(COST_API_EQUIVALENT),
                require(COST),
                require(COST_UNCACHED_CENTS),
                require(COST_CACHE_CREATE_CENTS),
                require(COST_CACHE_READ_CENTS),
                require(COST_OUTPUT_CENTS),
                require(COST_REASONING_CENTS),
                require(COST_PER_SUCCESS),
                require(TOKENS_PER_SUCCESS),
                require(TIME_PER_SUCCESS),
                require(LINES_ADDED),
                require(LINES_REMOVED),
                require(LINES_CHANGED),
                require(HARNESS_WALL),
                require(HARNESS_RSS),
                require(RUNTIME_P50),
                require(RUNTIME_P95),
                require(RUNTIME_P99),
                require(THROUGHPUT),
                require(MEMORY),
                require(STARTUP),
                require(COLD_START),
                require(WARM_LATENCY),
                require(CPU_TIME),
                require(EXECUTION)
        );
    }

    public static List<MetricSpec> all() {
        return List.copyOf(ALL.values());
    }

    public static MetricSpec inferredRuntime(String id) {
        boolean higherBetter = id.contains("throughput") || id.endsWith(".correct") || id.endsWith(".cancelled_ok");
        return MetricSpec.of(id, humanizeRuntime(id), "performance", higherBetter, true, true, id);
    }

    public static String humanizeRuntime(String id) {
        String name = id;
        if (name.startsWith("track.optimized_runtime.")) {
            name = name.substring("track.optimized_runtime.".length()) + " (optimized runtime)";
        } else if (name.startsWith("track.agent_optimized.")) {
            name = name.substring("track.agent_optimized.".length()) + " (agent optimized)";
        }
        name = name.replace("runtime.", "").replace('_', ' ');
        return switch (name) {
            case "harness wall ms" -> "Harness wall time";
            case "harness peak rss bytes" -> "Harness peak RSS";
            case "p50 ms" -> "Worker p50";
            case "p95 ms" -> "Worker p95";
            case "p99 ms" -> "Worker p99";
            case "throughput ops" -> "Worker throughput";
            case "peak memory bytes" -> "Worker peak memory";
            case "startup ms" -> "Startup time";
            case "cold start ms" -> "Cold start";
            case "warm latency ms" -> "Warm latency";
            case "cpu time ms" -> "CPU time";
            case "execution ms" -> "Execution time";
            default -> name.isBlank() ? id : Character.toUpperCase(name.charAt(0)) + name.substring(1);
        };
    }

    public static String resourceForPerSuccess(String compositeId) {
        return switch (compositeId) {
            case COST_PER_SUCCESS -> COST;
            case TOKENS_PER_SUCCESS -> TOKENS;
            case TIME_PER_SUCCESS -> TIME_MS;
            default -> throw new IllegalArgumentException("Not a per-success metric: " + compositeId);
        };
    }
}
