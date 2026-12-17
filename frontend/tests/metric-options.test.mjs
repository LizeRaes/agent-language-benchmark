import test from "node:test";
import assert from "node:assert/strict";
import { metricOptions } from "../src/comparison/metricOptions.ts";

test("puts the primary metrics first, promotes at most three measured app metrics, and groups the rest", () => {
  const ids = [
    "code.lines_changed", "runtime.harness_wall_ms", "success_rate", "runtime.peak_memory_bytes",
    "tokens.total", "runtime.throughput_ops", "agent.wall_clock_ms", "runtime.p95_ms",
    "cost.provider_reported_usd", "cost.list_price_cents", "skill.observed_accesses", "agent.turns", "agent.tool_calls"
  ];
  const metrics = ids.map((id) => ({ id, label: id === "agent.wall_clock_ms" ? "Development time" : id }));
  const options = metricOptions(metrics);
  assert.deepEqual(options.map(({ id }) => id), [
    "cost.list_price_cents", "agent.wall_clock_ms", "success_rate",
    "runtime.p95_ms", "runtime.throughput_ops", "runtime.peak_memory_bytes",
    "code.lines_changed", "agent.turns", "agent.tool_calls",
    "tokens.total", "cost.provider_reported_usd", "runtime.harness_wall_ms",
    "skill.observed_accesses"
  ]);
  assert.equal(options[1].label, "Development time (agent time)");
  assert.equal(options[2].label, "Success rate (correctness)");
  assert.match(options[3].label, /\(app performance\)$/);
  assert.match(options[9].label, /\(agent cost\)$/);
  assert.deepEqual(options.filter(({ highlighted }) => highlighted).map(({ id }) => id),
    ["code.lines_changed", "agent.turns", "agent.tool_calls"]);
  assert.equal(metricOptions(metrics, new Set(["runtime.harness_wall_ms"]))[3].id, "runtime.harness_wall_ms");
});
