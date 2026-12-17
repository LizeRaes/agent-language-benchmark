import type { ContextSummary, ContextValue } from "./components/ExperimentContext";
export async function getJson<T>(path: string): Promise<T> {
  const response = await fetch(path);
  if (!response.ok) {
    throw new Error(await errorMessage(response));
  }
  return response.json() as Promise<T>;
}

export async function postJson<T>(path: string, body: unknown = {}): Promise<T> {
  return sendJson<T>(path, "POST", body);
}

export async function putJson<T>(path: string, body: unknown = {}): Promise<T> {
  return sendJson<T>(path, "PUT", body);
}

export async function deleteJson<T>(path: string): Promise<T> {
  const response = await fetch(path, { method: "DELETE" });
  if (!response.ok) throw new Error(await errorMessage(response));
  return response.json() as Promise<T>;
}

async function sendJson<T>(path: string, method: string, body: unknown): Promise<T> {
  const response = await fetch(path, {
    method,
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body)
  });
  if (!response.ok) {
    throw new Error(await errorMessage(response));
  }
  return response.json() as Promise<T>;
}

async function errorMessage(response: Response): Promise<string> {
  try {
    const body = await response.json();
    return body.detail || body.title || response.statusText;
  } catch {
    return response.statusText;
  }
}

export type AgentGuide = {
  installCommands: string[];
  envVars: Array<{ name: string; note: string }>;
  loginCommand?: string;
  envFileSnippet?: string;
  notes?: string;
};

export type AgentTestResult = {
  agent: string;
  ok: boolean;
  outcome: string;
  message: string;
  output: string;
  exitCode?: number | null;
  durationMs: number;
};

export type AgentStatus = {
  agent: string;
  displayName: string;
  readiness: string;
  executable?: string;
  version?: string;
  authMechanism: string;
  message: string;
  setupInstructions: string;
  suggestedModels: string[];
  bundledTools: string[];
  guide?: AgentGuide;
};

export type AgentParameterSpec = {
  id: string;
  label: string;
  type: string;
  description: string;
  options: string[];
};

export type AgentModelDiscovery = {
  models: string[];
  command: string;
  note: string;
  output: string;
};

export type PriceQuote = {
  id: string;
  label: string;
  defaultFallback: boolean;
  inputUsdPerMTok: number;
  cacheWriteUsdPerMTok: number;
  cachedUsdPerMTok: number;
  outputUsdPerMTok: number;
  reasoningUsdPerMTok: number;
  sourceUrl: string;
};

export type PriceSource = {
  label: string;
  url: string;
};

export type AgentPricing = {
  asOf: string;
  tableVersion: string;
  fallbackModel: string;
  notes: string;
  quotes: PriceQuote[];
  sources: PriceSource[];
};

export type AgentConfig = {
  status: AgentStatus;
  parameters: AgentParameterSpec[];
  defaultSettings: Record<string, string>;
  settings: Record<string, string>;
  models: AgentModelDiscovery;
  updateSupported: boolean;
  updateCommandHint: string;
  pricing?: AgentPricing;
};

export type AgentUpdateResult = {
  ok: boolean;
  command: string;
  message: string;
  output: string;
};

export type TaskFile = {
  path: string;
  name: string;
  size: number;
  binary?: boolean;
  content?: string;
  note?: string;
};

export type TaskLanguageSpec = {
  id: string;
  label: string;
  setupCommand?: string | null;
  buildCommand?: string | null;
  testCommand?: string;
  performanceCommand?: string | null;
  sourceRoots?: string[];
  hiddenTests?: Array<{ from: string; to: string }>;
  env?: Record<string, string>;
};

export type TaskDetail = TaskSummary & {
  specification?: string;
  prompt?: string;
  directory?: string;
  languageSpecs?: Record<string, TaskLanguageSpec>;
  tree?: Array<{ path: string; name: string; size: number }>;
};

export type TaskSummary = {
  id: string;
  family: string;
  version: string;
  category: string;
  categoryLabel: string;
  title: string;
  summary: string;
  languages: string[];
  hasPerformance?: boolean;
  performanceLanguages?: string[];
  expectedTime?: {
    agentSeconds: number;
    sampleCount: number;
    scope: "task" | "category" | "all" | "assumption";
    fromTimeouts?: boolean;
  };
  performance?: {
    kind: string;
    warmupIterations: number;
    measuredIterations: number;
    maxConcurrency: number;
  };
};

export type ExperimentMatrix = {
  taskIds: string[];
  taskTitles: string[];
  languages: string[];
  languageLabels: string[];
  languageSkills?: Record<string, string[]>;
  agents: string[];
  agentLabels: string[];
  models: string[];
  repetitions: number;
  concurrency: number;
  runAll: boolean;
};

export type ExperimentRow = {
  id: string;
  name: string;
  batchNumber?: number;
  batch_number?: number;
  batchLabel?: string;
  summary: string;
  description?: string | null;
  status: string;
  created_at: string;
  finished_at?: string;
  planned_attempts: number;
  launch_origin?: "user_launched" | "comparison_completion";
  run_count: number;
  successes: number;
  completed: number;
  active_runs: number;
  invalid_runs?: number;
  archived_runs?: number;
  archived?: boolean;
  favorite?: boolean;
  matrix?: ExperimentMatrix;
  batchId?: string;
  batch_id?: string;
  error?: string;
  estimatedCostUsd?: number | null;
  estimatedTotalCostUsd?: number;
  estimatedAgentSeconds?: number;
  imputedRuns?: number;
  assumedRuns?: number;
  pricedRuns?: number;
  unpricedRuns?: number;
  costNote?: string;
  runs?: RunRow[];
  reusedRuns?: RunRow[];
  context?: ContextSummary;
  provenanceVariation?: ContextValue[];
  researchQuestion?: string;
  hypothesis?: string;
};

export function formatUsd(value?: number | null): string {
  if (value == null || Number.isNaN(Number(value))) return "—";
  const n = Number(value);
  if (n > 0 && n < 0.005) return "<$0.01";
  return new Intl.NumberFormat("en-US", { style: "currency", currency: "USD" }).format(n);
}

export type RunRow = {
  id: string;
  run_number?: number;
  runNumber?: number;
  batch_number?: number;
  batchNumber?: number;
  batch_run_number?: number;
  batchRunNumber?: number;
  runLabel?: string;
  experiment_id: string;
  experiment_name?: string;
  task_id: string;
  taskTitle?: string;
  languageLabel?: string;
  languageKey?: string;
  skillId?: string | null;
  skillName?: string | null;
  agentLabel?: string;
  category: string;
  language: string;
  agent: string;
  model?: string;
  modelSnapshot?: string;
  model_snapshot?: string;
  tooling_profile: string;
  attempt_number: number;
  status: string;
  success?: number;
  tests_passed?: number;
  tests_failed?: number;
  tests_total?: number;
  created_at: string;
  finished_at?: string;
  error?: string;
  archived?: boolean | number;
  archive_comment?: string;
  invalid_reason?: string;
  live_total_tokens?: number;
  live_input_tokens?: number;
  live_output_tokens?: number;
  live_lines_added?: number;
  live_lines_removed?: number;
};

export const ATTRIBUTION = "Agentic Language Benchmark · github.com/lizeraes/agent-language-benchmark";

export const STATUS_LABELS: Record<string, string> = {
  queued: "Waiting in queue",
  preparing: "Setting up a fresh workspace",
  agent_running: "Agent is working",
  paused: "Paused",
  evaluating: "Running hidden tests",
  succeeded: "Finished — tests passed",
  failed: "Finished — tests failed",
  cancelled: "Stopped",
  timed_out: "Timed out",
  skipped: "Never started",
  infrastructure_error: "Setup or tooling error",
  invalid: "Invalid run"
};

export function statusLabel(status: string): string {
  return STATUS_LABELS[status] ?? status.replaceAll("_", " ");
}

export function runLabel(run: {
  runLabel?: string;
  batchNumber?: number;
  batch_number?: number;
  batchRunNumber?: number;
  batch_run_number?: number;
  runNumber?: number;
  run_number?: number;
  id?: string;
}): string {
  if (run.runLabel) return run.runLabel;
  const batch = run.batchNumber ?? run.batch_number;
  const index = run.batchRunNumber ?? run.batch_run_number;
  if (batch && index) return `Batch${batch}-run${index}`;
  const number = run.runNumber ?? run.run_number;
  if (number && number > 0) return `run${number}`;
  if (run.id && run.id.length >= 8) return run.id.slice(0, 8);
  return run.id || "run";
}

export function batchLabel(row: {
  batchLabel?: string;
  batchNumber?: number;
  batch_number?: number;
  name?: string;
}): string {
  if (row.batchLabel) return row.batchLabel;
  const number = row.batchNumber ?? row.batch_number;
  if (number && number > 0) return `Batch ${number}`;
  return row.name || "Batch";
}

export function batchTitle(row: {
  batchLabel?: string;
  batchNumber?: number;
  batch_number?: number;
  name?: string;
  summary?: string;
}): string {
  const batch = batchLabel(row);
  if (!row.name || row.name === batch) return batch;
  if (row.summary && row.name === row.summary && /runs each/.test(row.name)) {
    return batch;
  }
  return `${batch} · ${row.name}`;
}

export function comparisonTitle(row: {
  batchLabel?: string;
  batchNumber?: number;
  batch_number?: number;
  name?: string;
  summary?: string;
}): string {
  const batch = row.batchLabel || ((row.batchNumber ?? row.batch_number) ? `Batch ${row.batchNumber ?? row.batch_number}` : null);
  if (batch && (!row.name || row.name === batch)) return batch;
  if (batch && row.name) return `${batch} · ${row.name}`;
  return row.name || "Comparison";
}

export const experimentLabel = batchLabel;
export const experimentTitle = comparisonTitle;

export type LiveRun = {
  id: string;
  runId?: string;
  runNumber?: number;
  batchNumber?: number;
  batchRunNumber?: number;
  runLabel?: string;
  taskId: string;
  taskTitle: string;
  language: string;
  languageLabel?: string;
  baseLanguageLabel?: string;
  skillState?: string;
  mcpName?: string;
  jdkVersion?: string;
  skillId?: string | null;
  skillName?: string | null;
  agent: string;
  attempt: number;
  status: string;
  statusLabel: string;
  activityNote: string;
  inputTokens: number;
  outputTokens: number;
  totalTokens: number;
  linesAdded: number;
  linesRemoved: number;
  filesChanged: number;
  preview: string;
  rawStream?: string;
  eventCount?: number;
  tokensReported?: boolean;
  tokenHealth: "ok" | "stale" | "idle";
  streamHealth?: "ok" | "stale" | "idle";
  tokenNote?: string | null;
  codeHealth: "ok" | "stale" | "idle";
  secondsSinceToken: number | null;
  secondsSinceCode: number | null;
  lastTokenAt?: string | null;
  lastCodeAt?: string | null;
  startedAt?: string | null;
  endedAt?: string | null;
  clockRunning?: boolean;
  paused?: boolean;
  elapsedSeconds?: number | null;
  estimatedCostUsd?: number | null;
  estimatedTotalCostUsd?: number;
  estimatedAgentSeconds?: number;
  estimateMethod?: "reported" | "tokens" | "history" | "elapsed" | "assumption" | "not_started";
  cachedTokens?: number;
  active: boolean;
  error?: string;
};

export type LiveFeed = {
  polledAt: string;
  experimentId?: string | null;
  batchId?: string | null;
  scoped?: boolean;
  activeCount: number;
  staleCount: number;
  estimatedCostUsd?: number | null;
  estimatedTotalCostUsd?: number;
  estimatedAgentSeconds?: number;
  imputedRuns?: number;
  assumedRuns?: number;
  pricedRuns?: number;
  unpricedRuns?: number;
  costNote?: string;
  completedCount?: number;
  totalCount?: number;
  runs: LiveRun[];
};
