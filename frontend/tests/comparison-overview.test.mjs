import test from "node:test";
import assert from "node:assert/strict";
import { comparisonHeatmap, comparisonPoints, heatmapVariables, inferVariables, poolVersionLevels } from "../src/comparison/overview.ts";

const task = { id: "task", label: "Task" };
const agent = { id: "agent", label: "Agent" };
const metric = { id: "tokens.total", label: "Tokens", higherBetter: false, ratioOk: true };
const level = (key) => ({ key, label: key });

function run(taskKey, agentKey, value) {
  return { id: taskKey + agentKey, label: taskKey + agentKey, status: "succeeded", included: true,
    parameters: { task: level(taskKey), agent: level(agentKey) }, metrics: { [metric.id]: value } };
}

const sample = [run("A", "Gemini", 10), run("B", "Gemini", 12), run("C", "Gemini", 20),
  run("A", "Codex", 1), run("B", "Codex", 2), run("C", "Codex", 1)];

test("normalizes tokens against each agent's task baseline before averaging", () => {
  const { points, shared, baselineValue } = comparisonPoints(sample, [task], [agent], metric, true, 0);
  assert.equal(shared, 2);
  assert.deepEqual(points.map((point) => point.n), [2, 2, 2]);
  assert.equal(points[0].value, 0);
  assert.ok(Math.abs(baselineValue - Math.sqrt(10)) < .001);
  assert.ok(Math.abs(points[1].value - 100 * (Math.sqrt(2.4) - 1)) < .001);
  assert.ok(Math.abs(points[2].value - 100 * (Math.sqrt(2) - 1)) < .001);
});

test("heatmap keeps agent-specific baselines and identifies missing cells", () => {
  const { aggregate, points, columnBaselines } = comparisonHeatmap(sample.slice(0, -1), [task, agent], metric, true, 0);
  assert.ok(Math.abs(points.find((point) => point.levels[0].key === "B" && point.levels[1].key === "Gemini").value - 20) < .001);
  assert.equal(points.find((point) => point.levels[0].key === "C" && point.levels[1].key === "Codex").n, 0);
  assert.deepEqual(aggregate.map((point) => point.n), [1, 1, 1]);
  assert.ok(Math.abs(aggregate[2].value - 100) < .001);
  assert.deepEqual(columnBaselines.map(({ column, value }) => [column, Math.round(value)]), [["Codex", 1], ["Gemini", 10]]);
});

test("pools version families without mixing CLI agents or changing recorded values", () => {
  const data = {
    parameters: [{ id: "agentVersion", label: "Agent CLI version" }, { id: "jdk", label: "JDK version" }],
    runs: [
      { parameters: { agentVersion: { key: "claude-code:2.1.335", label: "2.1.335" }, jdk: level("25-ea") } },
      { parameters: { agentVersion: { key: "claude-code:2.1.336", label: "2.1.336" }, jdk: level("25.0.5.1") } },
      { parameters: { agentVersion: { key: "other:2.1.336", label: "2.1.336" }, jdk: level("21") } },
      { parameters: {} }
    ],
    candidates: []
  };
  const pooled = poolVersionLevels(data);
  assert.equal(pooled.summary.length, 2);
  assert.equal(pooled.data.runs[0].parameters.agentVersion.key, pooled.data.runs[1].parameters.agentVersion.key);
  assert.notEqual(pooled.data.runs[0].parameters.agentVersion.key, pooled.data.runs[2].parameters.agentVersion.key);
  assert.equal(pooled.data.runs[1].parameters.jdk.key, pooled.data.runs[0].parameters.jdk.key);
  assert.deepEqual(pooled.data.runs[3].parameters, {});
  assert.equal(data.runs[0].parameters.jdk.key, "25-ea");
  const explicit = poolVersionLevels({ ...data, analysis: { poolVersions: false,
    versionGroups: { jdk: [{ members: ["25-ea", "21"] }] } } });
  assert.equal(explicit.summary.length, 1);
  assert.equal(explicit.data.runs[0].parameters.jdk.key, explicit.data.runs[2].parameters.jdk.key);
  assert.equal(explicit.data.runs[1].parameters.jdk.key, "25.0.5.1");
  const cliOnly = poolVersionLevels({ ...data, analysis: { poolVersions: false, poolCliVersions: true } });
  assert.deepEqual(cliOnly.summary.map(({ parameter }) => parameter), ["Agent CLI version"]);
  const jdkOnly = poolVersionLevels({ ...data, analysis: { poolJdkVersions: true, poolCliVersions: false } });
  assert.deepEqual(jdkOnly.summary.map(({ parameter }) => parameter), ["JDK version"]);
});

test("heatmap takes interests in priority order, then fills from the other varying inputs", () => {
  const mcp = { id: "mcp", label: "MCP" };
  const skill = { id: "skill", label: "Skill" };
  const varying = [task, skill, mcp];
  const priority = ["skill", "mcp", "task"];
  assert.deepEqual(heatmapVariables(varying, ["task", "mcp"], priority), [mcp, task]);
  assert.deepEqual(heatmapVariables(varying, ["task"], priority), [task, skill]);
  assert.deepEqual(heatmapVariables(varying, [], priority), [skill, mcp]);
  assert.deepEqual(heatmapVariables([task], ["skill"], priority), [task]);
});

test("infers chart variables from the plan or the usual inputs for a run-only comparison", () => {
  const axes = [task, agent, { id: "jdk", label: "JDK version" }];
  assert.deepEqual(inferVariables(axes, ["task"]), ["task"]);
  assert.deepEqual(inferVariables(axes), ["task", "agent"]);
});
