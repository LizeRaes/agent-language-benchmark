type Metric = { id: string; label: string };

const costMetrics = ["cost.list_price_cents", "cost.api_equivalent_usd", "cost.provider_reported_usd", "cost.estimated_usd"];
const timeMetrics = ["agent.wall_clock_ms", "agent.active_ms"];
const performanceMetrics = [
  "runtime.p95_ms", "runtime.throughput_ops", "runtime.peak_memory_bytes",
  "runtime.harness_peak_rss_bytes", "runtime.harness_wall_ms", "runtime.execution_ms", "runtime.p50_ms"
];
const categories = ["agent cost", "agent time", "correctness", "app performance", "code changes", "agent activity", "other"];
const highlightedMetrics = ["code.lines_changed", "agent.turns", "agent.tool_calls"];

function category(id: string) {
  if (id.startsWith("cost") || id.startsWith("tokens")) return "agent cost";
  if (timeMetrics.includes(id) || id === "time_per_success") return "agent time";
  if (id === "success_rate" || id.startsWith("tests.") || id.startsWith("build.")) return "correctness";
  if (id.startsWith("runtime.") || id.startsWith("track.")) return "app performance";
  if (id.startsWith("code.")) return "code changes";
  if (id.startsWith("agent.") || id.startsWith("skill.") || id.startsWith("mcp.")) return "agent activity";
  return "other";
}

export function metricOptions(metrics: Metric[], measuredPerformance?: Set<string>) {
  const ids = new Set(metrics.map(({ id }) => id));
  const performance = [...new Set([...performanceMetrics, ...ids])]
    .filter((id) => ids.has(id) && category(id) === "app performance" &&
      (!measuredPerformance || measuredPerformance.has(id)));
  const priority = [
    costMetrics.find((id) => ids.has(id)),
    timeMetrics.find((id) => ids.has(id)),
    "success_rate",
    ...performance.slice(0, 3),
    ...highlightedMetrics
  ];
  return metrics.map(({ id, label }) => {
    const group = category(id);
    const pinned = priority.indexOf(id);
    const name = id === "success_rate" ? "Success rate" : label;
    return {
      id, name, category: group, label: `${name} (${group})`, highlighted: highlightedMetrics.includes(id),
      order: pinned >= 0 ? pinned : priority.length + categories.indexOf(group)
    };
  }).sort((a, b) => a.order - b.order);
}
