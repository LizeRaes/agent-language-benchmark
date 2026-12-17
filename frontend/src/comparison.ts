import { formatUsd } from "./api";

export { formatUsd };

export type AnalyzeQuery = {
  compare: string;
  agents: string[];
  languages: string[];
  categories: string[];
  taskIds: string[];
  models: string[];
  batchIds: string[];
  performanceTracks: string[];
  controls: string[];
  metrics: string[];
  weighting: string;
  categoryWeights: Record<string, number>;
  baseline: string;
  outcome: string;
  commonSupport: string;
  includeInvalid: boolean;
  includeArchived: boolean;
  includeInfrastructure: boolean;
  includeActive: boolean;
  minTasks: number;
  minRuns: number;
  bootstrapSeed: number;
  bootstrapSamples: number;
};

export type MetricEstimate = {
  id: string;
  rawMean: number | null;
  rawMedian: number | null;
  rawN: number | null;
  adjustedMean: number | null;
  adjustedMedian: number | null;
  adjustedAvailable: boolean;
  adjustedUnavailableReason?: string | null;
  relativeToBaseline?: number | null;
  percentDiff?: number | null;
  absDiff?: number | null;
  ciLow?: number | null;
  ciHigh?: number | null;
  matchedTasks?: number | null;
  eligibleRuns?: number | null;
  includedAdjusted?: number | null;
  unbounded?: boolean;
  lowEvidence?: boolean;
  incomplete?: boolean;
  note?: string | null;
  strata?: Array<{ key: string; taskId?: string; category?: string; n: number; mean: number | null; weight: number | null }>;
};

export type GroupResult = {
  key: string;
  label: string;
  runs: number;
  eligibleRuns: number;
  tasks: number;
  matchedTasks: number;
  coverage: number | null;
  lowEvidence: boolean;
  metrics: Record<string, MetricEstimate>;
};

export type AnalyzeReport = {
  methodVersion: string;
  compare: string;
  compareLabel: string;
  controls: string[];
  weighting: string;
  weightingNote: string;
  baseline: string | null;
  adjustedAvailable: boolean;
  adjustedUnavailableReason?: string | null;
  dataset: {
    totalRuns: number;
    selectedRuns: number;
    successfulRuns: number;
    failedRuns: number;
    invalidRuns: number;
    infrastructureRuns: number;
    archivedRuns: number;
    uniqueTasks: number;
    uniqueAgents: number;
    uniqueLanguages: number;
    uniqueTaskTypes: number;
    observedCombinations: number;
    missingCombinations: number;
    matchedCoverage: number;
  };
  support: {
    selectedRuns: number;
    eligibleRuns: number;
    includedAdjusted: number;
    excludedAdjusted: number;
    totalStrata: number;
    sharedStrata: number;
    coveragePct: number | null;
    sharedStratumKeys: string[];
    missing: Array<{ agent: string; language: string; category: string; reason: string }>;
    exclusionCounts: Record<string, number>;
  };
  combinations: Array<{
    agent: string;
    language: string;
    category: string;
    runs: number;
    tasks: number;
    successes: number;
    failures: number;
    successRate: number | null;
    eligibleRuns: number;
    includedAdjusted: number;
    taskIds: string[];
  }>;
  heatmap: Array<{
    agent: string;
    language: string;
    runs: number;
    tasks: number;
    successes: number;
    includedAdjusted?: number;
    missing: boolean;
  }>;
  groups: GroupResult[];
  metrics: Array<{
    id: string;
    label: string;
    family: string;
    higherBetter: boolean;
    successOnly: boolean;
    composite: boolean;
    availabilityNote?: string | null;
  }>;
  weights: Array<{ key: string; taskId?: string; category?: string; weight: number; groupsPresent: number }>;
  excluded: Array<{ runId: string; reason: string; group: string; taskId: string; language: string; agent: string }>;
  warnings: string[];
  interaction: Array<{
    agent: string;
    language: string;
    missing: boolean;
    runs?: number;
    successes?: number;
    eligibleRuns?: number;
    includedAdjusted?: number;
    matchedTasks: number;
    lowEvidence: boolean;
    raw?: Record<string, number>;
    adjusted: Record<string, number>;
    nByMetric?: Record<string, number>;
  }>;
  pareto: {
    xMetric: string;
    yMetric: string;
    xLabel: string;
    yLabel: string;
    note: string;
    points: Array<{
      agent: string;
      language: string;
      key: string;
      x: number | null;
      y: number | null;
      onFrontier: boolean;
      missing: boolean;
      matchedTasks: number;
      lowEvidence: boolean;
    }>;
  };
  guidelines: {
    agents: string[];
    categories: string[];
    profiles: Array<{
      id: string;
      label: string;
      cells: Array<{
        profile: string;
        agent: string;
        category: string;
        language?: string | null;
        reason: string;
        matchedTasks: number;
        insufficient: boolean;
        lowEvidence: boolean;
      }>;
    }>;
  };
};

export const DEFAULT_HEAT_METRIC = "cost.list_price_cents";

export const DEFAULT_QUERY: AnalyzeQuery = {
  compare: "language",
  agents: [],
  languages: [],
  categories: [],
  taskIds: [],
  models: [],
  batchIds: [],
  performanceTracks: [],
  controls: [],
  metrics: [],
  weighting: "equal_task",
  categoryWeights: {},
  baseline: "",
  outcome: "all",
  commonSupport: "intersection",
  includeInvalid: false,
  includeArchived: false,
  includeInfrastructure: false,
  includeActive: false,
  minTasks: 3,
  minRuns: 5,
  bootstrapSeed: 42,
  bootstrapSamples: 400
};

export type Preset = {
  id: string;
  label: string;
  patch: Partial<AnalyzeQuery> & { focusMetric?: string };
};

export const PRESETS: Preset[] = [
  { id: "lang-for-agent", label: "Which language works best for this agent?", patch: { compare: "language", controls: ["agent", "task_id"], weighting: "equal_task", focusMetric: "success_rate" } },
  { id: "agent-for-lang", label: "Which agent works best for this language?", patch: { compare: "agent", controls: ["language", "task_id"], weighting: "equal_task", focusMetric: "success_rate" } },
  { id: "combo-for-type", label: "Which agent-language combination works best for this task type?", patch: { compare: "agent_language", controls: ["task_id"], weighting: "equal_task", focusMetric: "success_rate" } },
  { id: "token-efficient", label: "Which language is most token-efficient?", patch: { compare: "language", controls: ["agent", "task_id"], weighting: "equal_task", focusMetric: "tokens.total" } },
  { id: "highest-success", label: "Which combination achieves the highest implementation success?", patch: { compare: "agent_language", controls: ["task_id"], weighting: "equal_task", focusMetric: "success_rate" } },
  { id: "fastest-code", label: "Which combination produces the fastest resulting code?", patch: { compare: "language", controls: ["agent", "task_id", "performance_track"], outcome: "successful", focusMetric: "runtime.harness_wall_ms" } },
  { id: "runtime-track", label: "What do documented runtime optimizations change?", patch: { compare: "performance_track", controls: ["agent", "language", "task_id"], outcome: "successful", focusMetric: "runtime.harness_wall_ms" } },
  { id: "consistent-lang", label: "Which language is most consistent across agents?", patch: { compare: "language", controls: ["agent", "task_id"], weighting: "equal_task", focusMetric: "tokens.total" } },
  { id: "across-types", label: "How does language suitability change across task types?", patch: { compare: "language", controls: ["agent", "task_id"], weighting: "hierarchical", focusMetric: "success_rate" } },
  { id: "raw-vs-adj", label: "How much do raw and adjusted results differ?", patch: { compare: "agent", controls: ["language", "task_id"], weighting: "equal_task", focusMetric: "tokens.total" } },
  { id: "need-runs", label: "Where do we need more benchmark runs?", patch: { compare: "agent_language", controls: ["task_id"], weighting: "equal_task", focusMetric: "success_rate" } }
];

export function formatTokenCount(
  value: number | null | undefined,
  peers?: Array<number | null | undefined>
): string {
  if (value == null || Number.isNaN(value)) return "—";
  const max = maxAbs(peers, value);
  if (max >= 1_000_000) return `${trimNumber(value / 1_000_000)}M`;
  if (max >= 1000) return `${trimNumber(value / 1000)}k`;
  return String(Math.round(value));
}

export function formatMetric(
  id: string,
  value: number | null | undefined,
  unbounded?: boolean,
  peers?: Array<number | null | undefined>
): string {
  if (unbounded) return "unbounded";
  if (value == null || Number.isNaN(value)) return "—";
  if (id === "success_rate" || id === "build.success") return `${(value * 100).toFixed(0)}%`;
  if (id === "tests.pass_rate") return `${value.toFixed(0)}%`;
  if (id === "cost.list_price_cents") return formatUsd(value / 100);
  if (id === "cost.api_equivalent_usd" || id === "cost.estimated_usd") return formatUsd(value);
  if (id.includes("cost") && id.includes("cents")) return formatUsd(value / 100);
  if (id.includes("cost")) return formatUsd(value);
  if (id.includes("wall_clock") || id === "time_per_success") {
    return formatDurationMs(value);
  }
  if (id.includes("tokens")) return formatTokenCount(value, peers);
  if (id === "code.lines_added") return `+${Math.round(value)}`;
  if (id === "code.lines_removed") return `−${Math.round(value)}`;
  if (id.includes("lines")) return `${Math.round(value)}`;
  if (id.includes("throughput")) return formatThroughput(value, maxAbs(peers, value));
  if (id.includes("rss") || id.includes("memory") || id.includes("bytes")) return compact(value) + " B";
  if (isFineDuration(id)) {
    return formatFineDurationMs(value, maxAbs(peers, value));
  }
  if (Math.abs(value) >= 100) return compact(value);
  if (Math.abs(value) >= 10) return value.toFixed(1);
  return value.toFixed(2);
}

export function axisName(id: string, fallback?: string): string {
  if (id === "success_rate" || id === "build.success") return "Success rate (%)";
  if (id === "tokens.viz.input" || id === "tokens.uncached_input") return "Input tokens";
  if (id === "tokens.viz.cache" || id === "tokens.cache_read") return "Cached input";
  if (id === "tokens.viz.output") return "Output tokens";
  if (id === "tokens.cache_creation") return "Cache writes";
  if (id === "tokens.unclassified") return "Unclassified tokens";
  if (id === "tokens.reasoning") return "Reasoning tokens";
  if (id.includes("tokens")) return "Tokens";
  if (id.includes("wall_clock") || id === "time_per_success") return "Implementation time";
  if (id === "cost.list_price_cents") return "API-equivalent cost (USD)";
  if (id === "cost.api_equivalent_usd") return "API-equivalent cost (USD)";
  if (id === "cost.provider_reported_usd") return "Reported cost (USD)";
  if (id === "cost_per_success") return "Cost per success (USD)";
  if (id.includes("cost")) return "Cost (USD)";
  if (id === "code.lines_added") return "Lines added";
  if (id === "code.lines_removed") return "Lines deleted";
  if (id.includes("lines")) return "Lines changed";
  if (id.includes("throughput")) return "Worker throughput";
  if (id.includes("harness_wall")) return "Harness wall";
  if (id.includes("harness_peak_rss") || id.includes("peak_rss")) return "Harness peak RSS";
  if (id.includes("peak_memory") || id.includes("memory")) return "Peak RSS";
  if (id.includes("p50")) return "Worker p50";
  if (id.includes("p99")) return "Worker p99";
  if (id.includes("startup")) return "Startup";
  if (id.includes("cold_start")) return "Cold start";
  if (id.includes("warm_latency")) return "Warm latency";
  if (id.includes("p95") || id.includes("runtime")) return "Worker p95";
  return fallback || id;
}

export function formatDurationMs(value: number): string {
  const abs = Math.abs(value);
  if (abs < 1000) return `${Math.round(value)} ms`;
  const seconds = value / 1000;
  if (Math.abs(seconds) < 60) {
    return `${Math.abs(seconds) < 10 ? seconds.toFixed(1) : Math.round(seconds)}s`;
  }
  const minutes = seconds / 60;
  if (Math.abs(minutes) < 60) {
    return `${Math.abs(minutes) < 10 ? minutes.toFixed(1) : minutes.toFixed(0)} min`;
  }
  return `${(minutes / 60).toFixed(1)} h`;
}

export function formatRelative(value: number | null | undefined): string {
  if (value == null || Number.isNaN(value)) return "—";
  return `×${value.toFixed(2)}`;
}

function compact(value: number): string {
  if (Math.abs(value) >= 1_000_000) return `${(value / 1_000_000).toFixed(1)}M`;
  if (Math.abs(value) >= 1000) return `${(value / 1000).toFixed(1)}k`;
  return Math.round(value).toString();
}

function isFineDuration(id: string): boolean {
  return id.includes("runtime") || (id.endsWith("_ms") && !id.includes("wall_clock"));
}

function maxAbs(peers: Array<number | null | undefined> | undefined, fallback: number): number {
  const nums = (peers ?? [])
    .filter((item): item is number => item != null && Number.isFinite(item))
    .map((item) => Math.abs(item));
  if (nums.length === 0) return Math.abs(fallback);
  return Math.max(...nums, Math.abs(fallback));
}

function formatFineDurationMs(value: number, rangeMs: number): string {
  const max = rangeMs > 0 ? rangeMs : Math.abs(value);
  if (max > 0 && max < 1) {
    return `${trimNumber(value * 1000)}µs`;
  }
  if (max < 10) {
    return `${trimNumber(value, 1)}ms`;
  }
  if (max < 1000) {
    return `${trimNumber(value, 0)}ms`;
  }
  return formatDurationMs(value);
}

function formatThroughput(value: number, range: number): string {
  const max = range > 0 ? range : Math.abs(value);
  if (max >= 1_000_000_000) return `${trimNumber(value / 1_000_000_000)}B ops/s`;
  if (max >= 1_000_000) return `${trimNumber(value / 1_000_000)}M ops/s`;
  if (max >= 1000) return `${trimNumber(value / 1000)}k ops/s`;
  return `${trimNumber(value, 0)} ops/s`;
}

function trimNumber(value: number, maxDecimals = 1): string {
  const abs = Math.abs(value);
  let decimals = maxDecimals;
  if (abs >= 100) decimals = 0;
  else if (abs >= 10) decimals = Math.min(maxDecimals, 1);
  else if (abs >= 1) decimals = maxDecimals;
  else if (abs > 0) decimals = Math.max(maxDecimals, abs >= 0.1 ? 1 : abs >= 0.01 ? 2 : 3);
  else decimals = 0;
  const text = value.toFixed(decimals);
  return text.replace(/(\.\d*?)0+$/, "$1").replace(/\.$/, "");
}

export function queryFromSearch(params: URLSearchParams): Partial<AnalyzeQuery> & { focusMetric?: string; tab?: string } {
  const list = (key: string) => {
    const value = params.get(key);
    return value ? value.split(",").filter(Boolean) : undefined;
  };
  return {
    compare: params.get("compare") || undefined,
    agents: list("agents"),
    languages: list("languages"),
    categories: list("categories"),
    taskIds: list("tasks"),
    weighting: params.get("weighting") || undefined,
    baseline: params.get("baseline") || undefined,
    outcome: params.get("outcome") || undefined,
    commonSupport: params.get("support") || undefined,
    focusMetric: heatMetricFromSearch(params),
    tab: params.get("tab") || undefined
  };
}

export function heatMetricFromSearch(params: URLSearchParams): string {
  const heat = params.get("heat");
  if (heat) return heat;
  const legacy = params.get("metric");
  if (!legacy || legacy === "tokens.total") return DEFAULT_HEAT_METRIC;
  return legacy;
}

export function queryToSearch(query: AnalyzeQuery, focusMetric: string, extra?: Record<string, string | undefined>): URLSearchParams {
  const params = new URLSearchParams();
  params.set("compare", query.compare);
  if (query.agents.length) params.set("agents", query.agents.join(","));
  if (query.languages.length) params.set("languages", query.languages.join(","));
  if (query.categories.length) params.set("categories", query.categories.join(","));
  if (query.taskIds.length) params.set("tasks", query.taskIds.join(","));
  params.set("weighting", query.weighting);
  if (query.baseline) params.set("baseline", query.baseline);
  if (query.outcome !== "all") params.set("outcome", query.outcome);
  params.set("heat", focusMetric || DEFAULT_HEAT_METRIC);
  if (extra) {
    for (const [key, value] of Object.entries(extra)) {
      if (value) params.set(key, value);
    }
  }
  return params;
}

export function categoryLabel(id: string): string {
  if (id === "bug_fix") return "Bugfix";
  if (id === "from_scratch") return "Greenfield";
  if (id === "feature_extension") return "Feature";
  return id;
}
