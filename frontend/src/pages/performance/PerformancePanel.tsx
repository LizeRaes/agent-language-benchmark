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
  settingsKind?: "default" | "custom" | "unknown";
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
  completedMeasurements: number;
  defaultMeasurements: number;
  customMeasurements: number;
  unknownSettingsMeasurements: number;
  unsuccessfulMeasurements: number;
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
  maxTargetMeasurements: number;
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
  const [targetText, setTargetText] = useState("3");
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
    setSnapshot(null);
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
  }, [job?.id, job?.status, query]);

  const eligible = snapshot?.runs.filter((run) => run.eligible) ?? [];
  const skipped = snapshot?.runs.filter((run) => !run.eligible) ?? [];
  const target = optionalCount(targetText);
  const validTarget = target != null && target >= 1 && target <= (snapshot?.maxTargetMeasurements ?? 100);
  const missing = validTarget ? eligible.reduce((total, run) => total + Math.max(0, target - run.completedMeasurements), 0) : 0;

  async function start() {
    setBusy(true);
    setError(null);
    try {
      const next = await postJson<Job>("/api/performance", {
        runIds: eligible.map((run) => run.id),
        targetMeasurements: target,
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
      if (next.status !== "running") await load();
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
              ? `Completed ${job.done} of ${job.total} measurements. ${job.failed} failed.`
              : job.total === 0 ? "The selected runs already meet the target."
                : `Completed ${job.done} performance measurement${job.done === 1 ? "" : "s"}.`}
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
          <label className="count-field">
            Target successful measurements per run
            <input className="plain-number" inputMode="numeric" value={targetText} disabled={busy || running}
              onChange={(event) => setTargetText(digits(event.target.value))} />
          </label>
          <p className="caption">Successful measurements with any settings count toward the target. Missing measurements use the settings above.</p>
          {!validTarget && <p className="caption">Enter a target between 1 and {snapshot?.maxTargetMeasurements ?? 100}.</p>}
          <div className="row">
            <button onClick={() => void start()} disabled={busy || running || !validTarget || missing === 0}>
              {running ? "Measuring…" : `Run ${missing} missing performance measurement${missing === 1 ? "" : "s"}`}
            </button>
            {!running && validTarget && eligible.length > 0 && missing === 0 && <span className="caption">Target met for all eligible runs.</span>}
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
            {run.sessions.length > 0 && <button className="secondary compact" aria-expanded={openRun === run.id}
              onClick={() => setOpenRun(openRun === run.id ? null : run.id)}>
              {openRun === run.id ? "Hide measurement history" : "Measurement history"}
            </button>}
          </div>
          <div className="row" style={{ gap: 8, marginBottom: 10 }}>
            <TaskChip id={String(run.taskId || "")} />
            <LanguageChip id={String(run.languageKey || run.language || "")} label={run.languageLabel} />
            <AgentChip id={String(run.agent || "")} />
            {!run.eligible ? <span className="badge warn">{run.skipReason}</span> : null}
          </div>
          <p className="caption">
            <strong>{run.defaultMeasurements} default · {run.customMeasurements} non-default</strong>
            {run.unknownSettingsMeasurements > 0 && ` · ${run.unknownSettingsMeasurements} with unrecorded settings`}
            {run.unsuccessfulMeasurements > 0 && ` · ${run.unsuccessfulMeasurements} failed or interrupted`}
            {run.eligible && validTarget && ` · ${Math.max(0, target - run.completedMeasurements)} missing`}
          </p>
          {openRun === run.id && (
            <div className="session-list">
              {run.sessions.map((session, index) => (
                <SessionMetrics key={session.id} session={session} latest={index === 0} />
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
        {session.settingsKind === "default" ? "Default settings · " : session.settingsKind === "custom" ? "Non-default settings · " : "Settings unrecorded · "}
        {session.tracks?.replaceAll("_", " ") || "out of the box"}
        {session.created_at ? ` · ${new Date(session.created_at).toLocaleString()}` : ""}
        {session.status !== "succeeded" ? ` · ${session.status}` : ""}
        {session.error ? ` · ${session.error}` : ""}
      </p>
      {metrics.length === 0 ? (
        <p className="caption">No numeric measurements were stored.</p>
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
