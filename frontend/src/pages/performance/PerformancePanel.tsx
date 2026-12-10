import { useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { formatMetric } from "../../comparison";
import { getJson, postJson, runLabel, type ExperimentRow } from "../../api";
import { AgentChip, LanguageChip, TaskChip } from "../../tags";

export type PerfScope = {
  runId?: string;
  batchId?: string;
  batchIds?: string[];
  comparisonId?: string;
  runIds?: string[];
};

type PerfMetric = {
  name: string;
  value: number | null;
  unit?: string | null;
  n?: number | null;
  explanation?: string | null;
};

type PerfSession = {
  id: string;
  run_id?: string;
  created_at?: string;
  finished_at?: string;
  status: string;
  tracks?: string;
  settings_json?: string;
  error?: string | null;
  imported?: boolean;
  metrics?: PerfMetric[];
};

type PerfRun = {
  id: string;
  taskId?: string;
  language?: string;
  languageKey?: string;
  languageLabel?: string;
  agent?: string;
  status?: string;
  success?: number | boolean;
  eligible: boolean;
  skipReason?: string | null;
  run_number?: number;
  batch_number?: number;
  batch_run_number?: number;
  sessions: PerfSession[];
  lastSession?: PerfSession | null;
};

type Snapshot = {
  runs: PerfRun[];
  eligible: number;
  observedMetrics: string[];
};

type Job = {
  id: string;
  status: string;
  total: number;
  done: number;
  failed: number;
  currentRunId?: string | null;
  message?: string;
  results?: Array<{ runId: string; ok: boolean; error?: string | null; metrics?: number }>;
};

const MEASURE_TRACKS = [
  { id: "out_of_the_box", label: "Out of the box", question: "Default runtime on the stored program." },
  { id: "optimized_runtime", label: "Optimized runtime", question: "Documented runtime flags on the same stored program." }
];

export function PerformancePanel({
  scope,
  embedded,
  onMeasured
}: {
  scope: PerfScope;
  embedded?: boolean;
  onMeasured?: () => void;
}) {
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [tracks, setTracks] = useState<string[]>(["out_of_the_box"]);
  const [warmupText, setWarmupText] = useState("");
  const [measuredText, setMeasuredText] = useState("");
  const [forksText, setForksText] = useState("3");
  const [workloadSize, setWorkloadSize] = useState(1_000_000);
  const [job, setJob] = useState<Job | null>(null);
  const [busy, setBusy] = useState(false);
  const [openRun, setOpenRun] = useState<string | null>(null);

  const query = useMemo(() => scopeQuery(scope), [scope]);
  const running = job?.status === "running";

  async function load() {
    const next = await getJson<Snapshot>(`/api/performance${query}`);
    setSnapshot(next);
  }

  useEffect(() => {
    let cancelled = false;
    setError(null);
    getJson<Snapshot>(`/api/performance${query}`)
      .then((next) => {
        if (!cancelled) setSnapshot(next);
      })
      .catch((e) => {
        if (!cancelled) setError(e instanceof Error ? e.message : String(e));
      });
    return () => {
      cancelled = true;
    };
  }, [query]);

  useEffect(() => {
    if (!job || job.status !== "running") return;
    const timer = window.setInterval(() => {
      getJson<Job>(`/api/performance/jobs/${job.id}`)
        .then((next) => {
          setJob(next);
          if (next.status !== "running") {
            load().catch((e) => setError(e instanceof Error ? e.message : String(e)));
            onMeasured?.();
          }
        })
        .catch((e) => setError(e instanceof Error ? e.message : String(e)));
    }, 1500);
    return () => window.clearInterval(timer);
  }, [job?.id, job?.status]);

  const eligible = snapshot?.runs.filter((run) => run.eligible) ?? [];
  const skipped = snapshot?.runs.filter((run) => !run.eligible) ?? [];

  async function start() {
    setBusy(true);
    setError(null);
    try {
      const next = await postJson<Job>("/api/performance", {
        ...scopeBody(scope),
        performance: {
          enabled: true,
          tracks,
          warmupIterations: optionalCount(warmupText),
          measuredIterations: optionalCount(measuredText),
          forks: Math.max(1, parseInt(forksText, 10) || 3),
          workloadSize,
          optimizeBudgetMinutes: 5
        }
      });
      setJob(next);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  if (!hasScope(scope)) {
    return null;
  }

  return (
    <div className="perf-page">
      {!embedded && (
        <p className="lede">
          Harness runs sit on the stored program. Change warmup, forks, or tracks and measure again without regenerating code.
          Agent-optimized is a generation pass — it is not available here.
        </p>
      )}
      {error && <div className="notice bad">{error}</div>}
      {job && (
        <div className={`notice ${job.status === "succeeded" && !job.failed ? "" : job.failed ? "bad" : ""}`}>
          {job.status === "running"
            ? `${job.message || "Measuring"} · ${job.done + job.failed}/${job.total}`
            : job.failed
              ? `Finished with ${job.failed} failure${job.failed === 1 ? "" : "s"} of ${job.total}.`
              : `Finished ${job.done} run${job.done === 1 ? "" : "s"}. Latest session metrics are on each run.`}
        </div>
      )}

      <section className="card">
        <div className="section-head tight">
          <h2>Harness settings</h2>
          <span className="caption" style={{ margin: 0 }}>
            {eligible.length} eligible · {skipped.length} skipped
          </span>
        </div>
        <div className="perf-panel">
          <div className="choice-stack tracks">
            {MEASURE_TRACKS.map((track) => {
              const on = tracks.includes(track.id);
              return (
                <button
                  type="button"
                  key={track.id}
                  className={`choice choice-track ${on ? "selected" : ""}`}
                  onClick={() => setTracks(toggleTrack(tracks, track.id))}
                  disabled={running}
                >
                  <span className="choice-check">{on ? "✓" : ""}</span>
                  <span>
                    <strong>{track.label}</strong>
                    <small>{track.question}</small>
                  </span>
                </button>
              );
            })}
          </div>
          <div className="count-row">
            <label className="count-field">
              Warmup iterations
              <input className="plain-number" inputMode="numeric" value={warmupText} placeholder="Task default" disabled={running} onChange={(e) => setWarmupText(digits(e.target.value))} />
            </label>
            <label className="count-field">
              Measured iterations
              <input className="plain-number" inputMode="numeric" value={measuredText} placeholder="Task default" disabled={running} onChange={(e) => setMeasuredText(digits(e.target.value))} />
            </label>
          </div>
          <div className="count-row">
            <label className="count-field">
              Independent process forks
              <input className="plain-number" inputMode="numeric" value={forksText} disabled={running} onChange={(e) => setForksText(digits(e.target.value))} />
            </label>
            <label className="count-field">
              Workload size (records)
              <select value={String(workloadSize)} disabled={running} onChange={(e) => setWorkloadSize(Number(e.target.value))}>
                <option value="10000">10 thousand</option>
                <option value="100000">100 thousand</option>
                <option value="1000000">1 million</option>
                <option value="5000000">5 million</option>
              </select>
            </label>
          </div>
          <div className="row">
            <button onClick={() => void start()} disabled={busy || running || eligible.length === 0}>
              {running ? "Measuring…" : eligible.length === 1 ? "Measure this run" : `Measure ${eligible.length} runs`}
            </button>
            {snapshot?.observedMetrics?.length ? (
              <span className="caption" style={{ margin: 0 }}>
                Observed so far: {snapshot.observedMetrics.map(shortMetric).join(", ")}
              </span>
            ) : null}
          </div>
        </div>
      </section>

      {(snapshot?.runs ?? []).map((run) => (
        <section key={run.id} className="card">
          <div className="section-head tight">
            <h2>
              <Link to={`/runs/${run.id}`}>{runLabel(run)}</Link>
            </h2>
            <button className="secondary compact" onClick={() => setOpenRun(openRun === run.id ? null : run.id)}>
              {openRun === run.id ? "Hide sessions" : `${run.sessions.length} session${run.sessions.length === 1 ? "" : "s"}`}
            </button>
          </div>
          <div className="row" style={{ gap: 8, marginBottom: 10 }}>
            <TaskChip id={String(run.taskId || "")} />
            <LanguageChip id={String(run.languageKey || run.language || "")} label={run.languageLabel} />
            <AgentChip id={String(run.agent || "")} />
            {!run.eligible ? <span className="badge warn">{run.skipReason}</span> : null}
          </div>
          {run.lastSession ? <SessionMetrics session={run.lastSession} latest /> : <p className="caption">No performance session yet.</p>}
          {openRun === run.id && run.sessions.length > 1 && (
            <div className="session-list">
              {run.sessions.slice(1).map((session) => (
                <SessionMetrics key={session.id} session={session} />
              ))}
            </div>
          )}
        </section>
      ))}
    </div>
  );
}

export function PerformanceScopePicker({
  onPick
}: {
  onPick: (scope: PerfScope) => void;
}) {
  const [batches, setBatches] = useState<ExperimentRow[]>([]);
  const [comparisons, setComparisons] = useState<ExperimentRow[]>([]);
  const [runId, setRunId] = useState("");

  useEffect(() => {
    Promise.all([
      getJson<ExperimentRow[]>("/api/experiments").catch(() => [] as ExperimentRow[]),
      getJson<ExperimentRow[]>("/api/comparisons").catch(() => [] as ExperimentRow[])
    ]).then(([nextBatches, nextComparisons]) => {
      setBatches(nextBatches);
      setComparisons(nextComparisons);
    });
  }, []);

  return (
    <div className="card">
      <div className="cfg-grid">
        <label>
          Batch
          <select defaultValue="" onChange={(e) => e.target.value && onPick({ batchId: e.target.value })}>
            <option value="">Choose a batch…</option>
            {batches.map((batch) => (
              <option key={batch.id} value={batch.id}>{batch.name || batch.id}</option>
            ))}
          </select>
        </label>
        <label>
          Comparison
          <select defaultValue="" onChange={(e) => e.target.value && onPick({ comparisonId: e.target.value })}>
            <option value="">Choose a comparison…</option>
            {comparisons.map((comparison) => (
              <option key={comparison.id} value={comparison.id}>{comparison.name || comparison.id}</option>
            ))}
          </select>
        </label>
        <label>
          Run id
          <div className="row">
            <input value={runId} onChange={(e) => setRunId(e.target.value)} placeholder="Paste a run id" />
            <button className="secondary" disabled={!runId.trim()} onClick={() => onPick({ runId: runId.trim() })}>Open</button>
          </div>
        </label>
      </div>
    </div>
  );
}

function SessionMetrics({ session, latest }: { session: PerfSession; latest?: boolean }) {
  const metrics = session.metrics ?? [];
  return (
    <div className={`session-block ${latest ? "latest" : ""}`}>
      <p className="caption" style={{ marginTop: 0 }}>
        {latest ? "Latest · " : ""}
        {session.imported ? "Imported launch log · " : ""}
        {session.tracks?.replaceAll("_", " ") || "out of the box"}
        {session.created_at ? ` · ${new Date(session.created_at).toLocaleString()}` : ""}
        {session.status !== "succeeded" ? ` · ${session.status}` : ""}
        {session.error ? ` · ${session.error}` : ""}
      </p>
      {metrics.length === 0 ? (
        <p className="caption">This session stored no numeric fields.</p>
      ) : (
        <div className="metric-chips">
          {metrics.map((metric) => (
            <span key={metric.name} className="metric-chip">
              <strong>{formatMetric(metric.name, metric.value)}</strong>
              <small>{shortMetric(metric.name)}{metric.n ? ` · n=${metric.n}` : metric.explanation?.startsWith("n=") ? ` · ${metric.explanation}` : ""}</small>
            </span>
          ))}
        </div>
      )}
    </div>
  );
}

function hasScope(scope: PerfScope): boolean {
  return Boolean(scope.runId || scope.batchId || (scope.batchIds && scope.batchIds.length) || scope.comparisonId || (scope.runIds && scope.runIds.length));
}

function scopeQuery(scope: PerfScope): string {
  const params = new URLSearchParams();
  if (scope.runId) params.set("runId", scope.runId);
  if (scope.batchId) params.append("batchId", scope.batchId);
  for (const id of scope.batchIds ?? []) params.append("batchId", id);
  if (scope.comparisonId) params.set("comparisonId", scope.comparisonId);
  for (const id of scope.runIds ?? []) params.append("runIds", id);
  const text = params.toString();
  return text ? `?${text}` : "";
}

function scopeBody(scope: PerfScope): PerfScope {
  return {
    runId: scope.runId,
    batchId: scope.batchId,
    batchIds: scope.batchIds,
    comparisonId: scope.comparisonId,
    runIds: scope.runIds
  };
}

function toggleTrack(list: string[], id: string): string[] {
  const next = list.includes(id) ? list.filter((item) => item !== id) : [...list, id];
  return next.length === 0 ? ["out_of_the_box"] : next;
}

function digits(value: string): string {
  return value.replace(/[^\d]/g, "");
}

function optionalCount(value: string): number | null {
  if (!value.trim()) return null;
  const n = parseInt(value, 10);
  return Number.isFinite(n) ? n : null;
}

function shortMetric(id: string): string {
  return id
    .replace("track.optimized_runtime.runtime.", "opt ")
    .replace("track.agent_optimized.runtime.", "agent ")
    .replace("runtime.", "")
    .replaceAll("_", " ");
}
