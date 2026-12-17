import { useEffect, useRef, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import BatchOriginTag from "../components/BatchOriginTag";
import { batchTitle, formatUsd, getJson, postJson, runLabel, type ExperimentRow, type LiveFeed, type LiveRun } from "../api";
import { shortAgent } from "../tags";
import { formatAgentTime } from "../components/EstimateSummary";

export default function LivePage() {
  const [params, setParams] = useSearchParams();
  const batchId = params.get("batchId") || params.get("experimentId");
  const [feed, setFeed] = useState<LiveFeed | null>(null);
  const [batch, setBatch] = useState<ExperimentRow | null>(null);
  const [activeBatches, setActiveBatches] = useState<ExperimentRow[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [cancelResult, setCancelResult] = useState("");
  const [cancelling, setCancelling] = useState(false);
  const [pausing, setPausing] = useState(false);
  const [now, setNow] = useState(() => Date.now());
  const watching = (feed?.activeCount ?? 0) > 0;
  const timedOut = feed?.runs.filter((run) => run.status === "timed_out").length ?? 0;

  useEffect(() => {
    if (!watching) {
      return;
    }
    const id = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [watching]);

  useEffect(() => {
    setCancelResult("");
    if (!batchId) {
      setBatch(null);
      return;
    }
    let active = true;
    getJson<ExperimentRow>(`/api/experiments/${batchId}`)
      .then((result) => { if (active) setBatch(result); })
      .catch(() => { if (active) setBatch(null); });
    return () => { active = false; };
  }, [batchId]);

  useEffect(() => {
    let cancelled = false;
    async function poll() {
      try {
        const path = batchId ? `/api/live?batchId=${encodeURIComponent(batchId)}` : "/api/live";
        const [next, batches] = await Promise.all([
          getJson<LiveFeed>(path),
          batchId ? Promise.resolve([] as ExperimentRow[]) : getJson<ExperimentRow[]>("/api/experiments")
        ]);
        if (!cancelled) {
          setFeed(next);
          setActiveBatches(batches.filter((item) => ["queued", "running", "paused"].includes(item.status)));
          setError(null);
        }
      } catch (e) {
        if (!cancelled) {
          setError(e instanceof Error ? e.message : String(e));
        }
      }
    }
    poll();
    const id = window.setInterval(poll, watching ? 1000 : 5000);
    return () => {
      cancelled = true;
      window.clearInterval(id);
    };
  }, [batchId, watching]);

  if (error && !feed) return <p className="notice">{error}</p>;
  if (!feed) return <p className="lede">Connecting to live monitor…</p>;

  const currentBatch = batchId ? (batch?.id === batchId ? batch : null) : activeBatches.length === 1 ? activeBatches[0] : null;
  const cancelTarget = currentBatch && ["queued", "running", "paused"].includes(currentBatch.status)
    && (!batchId || feed.batchId !== batchId || feed.activeCount > 0) ? currentBatch : null;
  const cancelNumber = cancelTarget?.batchNumber ?? cancelTarget?.batch_number;
  const batchControls = cancelTarget ? (
    <div className="live-actions batch-controls">
      <button type="button" className="compact batch-pause" disabled={cancelling || pausing}
        onClick={() => toggleBatchPause(cancelTarget)}>
        {pausing ? "Updating…" : cancelTarget.status === "paused" ? "Resume batch" : "Pause batch"}
      </button>
      <button type="button" className="compact batch-cancel" disabled={cancelling || pausing} onClick={() => cancelBatch(cancelTarget)}>
        {cancelling ? "Cancelling…" : "Cancel current batch" + (cancelNumber == null ? "" : ` (${cancelNumber})`)}
      </button>
    </div>
  ) : null;

  async function toggleBatchPause(target: ExperimentRow) {
    setPausing(true);
    try {
      await postJson(`/api/experiments/${target.id}/${target.status === "paused" ? "resume" : "pause"}`, {});
      const next = await getJson<ExperimentRow>(`/api/experiments/${target.id}`);
      setBatch((current) => current?.id === target.id ? next : current);
      setActiveBatches((items) => items.map((item) => item.id === target.id ? next : item));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure));
    } finally {
      setPausing(false);
    }
  }

  async function cancelBatch(target: ExperimentRow) {
    setCancelling(true);
    setCancelResult("");
    try {
      const result = await postJson<{ cancelledPendingRuns: number }>(`/api/experiments/${target.id}/stop`, {});
      setActiveBatches((items) => items.filter((item) => item.id !== target.id));
      setBatch((current) => current?.id === target.id ? { ...current, status: "cancelled" } : current);
      setCancelResult(`${batchTitle(target)} cancelled. ${result.cancelledPendingRuns} pending runs cancelled.`);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure));
    } finally {
      setCancelling(false);
    }
  }

  return (
    <div>
      <div className="batch-heading">
        <h1>{batch ? batchTitle(batch) : "Live monitor"}</h1>
        {batch && <BatchOriginTag origin={batch.launch_origin} />}
      </div>
      <p className="lede">
        {batch ? <>{[batch.description, batch.summary].filter(Boolean).join(" ")} </> : null}
        {new Date(feed.polledAt).toLocaleTimeString()} · {feed.activeCount} busy{feed.staleCount ? ` · ${feed.staleCount} stale` : ""}
      </p>
      {!batchId && batchControls}
      {!batchId && activeBatches.length > 1 && <label>Choose an active batch
        <select value="" onChange={(event) => {
          if (event.target.value) setParams({ batchId: event.target.value });
        }}>
          <option value="">All batches</option>
          {activeBatches.map((item) => <option key={item.id} value={item.id}>{batchTitle(item)}</option>)}
        </select>
      </label>}
      {cancelResult && <p role="status" className="notice">{cancelResult}</p>}
      {feed.runs.length > 0 ? (
        <div className="live-summary">
          <div>
            <div className="metric">{formatUsd(feed.estimatedCostUsd)}<small>est. spent so far</small></div>
            {feed.imputedRuns ? <div className="split">Includes {feed.imputedRuns} inferred {feed.imputedRuns === 1 ? "cost" : "costs"}</div> : null}
          </div>
          <div>
            <div className="metric">{formatUsd(feed.estimatedTotalCostUsd)}<small>est. total cost</small></div>
            <div className="split">{formatAgentTime(feed.estimatedAgentSeconds)} est. total agent time</div>
          </div>
          <div className="live-progress">
            <div className="metric">{feed.completedCount ?? 0}/{feed.totalCount ?? feed.runs.length}<small>finished</small></div>
            {timedOut > 0 && <span className="badge bad">{timedOut} timed out</span>}
            <div className="progress-track" aria-label="Batch progress">
              <div className="progress-fill" style={{ width: progressPct(feed) }} />
            </div>
            {batchId && batchControls}
          </div>
        </div>
      ) : null}
      {error && <div className="notice">{error}</div>}
      {feed.runs.length === 0 ? (
        <div className="card">
          <p className="lede" style={{ margin: 0 }}>
            {batch
              ? "This batch has no stored runs."
              : <>Nothing is running. Launch a batch from <Link to="/setup">Launch batch</Link>.</>}
          </p>
        </div>
      ) : (
        <div className="live-grid">
          {feed.runs.map((run) => (
            <LiveCard
              key={run.id}
              run={run}
              now={now}
              polledAt={feed.polledAt}
              onError={setError}
            />
          ))}
        </div>
      )}
    </div>
  );
}

function LiveCard({
  run,
  now,
  polledAt,
  onError
}: {
  run: LiveRun;
  now: number;
  polledAt: string;
  onError: (message: string) => void;
}) {
  const previewRef = useRef<HTMLPreElement>(null);
  const [logMode, setLogMode] = useState<"raw" | "summary">(run.active ? "raw" : "summary");
  const raw = run.rawStream?.trim() ?? "";
  const summary = run.preview?.trim() ?? "";
  const logText = logMode === "raw"
    ? (raw || (run.active ? "No CLI stream lines yet…" : "No stream was captured."))
    : (summary || (run.active ? "Waiting for a human-readable event…" : "No agent output was captured."));
  const tokenCount = run.tokensReported ? (run.inputTokens + run.outputTokens || run.totalTokens) : null;
  useEffect(() => {
    const node = previewRef.current;
    if (node) {
      node.scrollTop = node.scrollHeight;
    }
  }, [logText, logMode]);

  return (
    <div className={`card live-card ${cardTone(run.status)}`}>
      <div className="live-head">
        <div className="live-title">
          <h2>{run.taskTitle}</h2>
          <span className={`badge ${badge(run.status)}`}>{run.statusLabel}</span>
        </div>
        <p className="live-meta live-parameters">
          <span>{runLabel(run)}</span>
          <span>Attempt {run.attempt}</span>
          <span>{run.baseLanguageLabel || run.languageLabel || run.language}</span>
          <span>{shortAgent(run.agent)}</span>
          <span>{run.skillId && run.skillId !== "without" ? `With skill ${run.skillName || run.skillId}` :
            run.skillState === "unknown" ? "Skill unrecorded" : "Without skill"}</span>
          <span>{run.mcpName ? `With MCP ${run.mcpName}` : "Without MCP"}</span>
          {run.language === "java" && <span>{run.jdkVersion ? `JDK ${run.jdkVersion}` : "JDK unrecorded"}</span>}
          <span><Link to={`/runs/${run.id}`}>Open run</Link></span>
        </p>
        {canPause(run) && (
          <div className="live-actions run-controls">
            <button type="button" className="compact batch-pause"
              onClick={() => postJson(`/api/runs/${run.id}/${run.paused || run.status === "paused" ? "resume" : "pause"}`, {})
                .catch((e) => onError(e instanceof Error ? e.message : String(e)))}>
              {run.paused || run.status === "paused" ? "Resume agent" : "Pause agent"}
            </button>
            <button type="button" className="compact batch-cancel"
              onClick={() => postJson(`/api/runs/${run.id}/stop`, {})
                .catch((e) => onError(e instanceof Error ? e.message : String(e)))}>
              Cancel run
            </button>
          </div>
        )}
      </div>
      <p className="activity">{run.activityNote}</p>
      <div className="live-metrics">
        <div>
          <div className="metric">{formatElapsed(elapsedSeconds(run, now, polledAt), waiting(run) && !run.paused && run.status !== "paused")}<small>{clockCaption(run).small}</small></div>
          <div className="split">{clockCaption(run).split}</div>
        </div>
        <div>
          <div className="metric">{tokenCount == null ? "—" : tokenCount}<small>tokens in+out</small></div>
          <div className="split">{tokenCount == null ? "not reported yet" : `${run.inputTokens} in · ${run.outputTokens} out`}</div>
        </div>
        <div>
          <div className="metric">{formatUsd(run.estimatedCostUsd)}<small>est. spent</small></div>
          {run.active && <div className="split">{formatUsd(run.estimatedTotalCostUsd)} est. total · {formatAgentTime(run.estimatedAgentSeconds)} agent time</div>}
        </div>
        <div>
          <div className="metric">+{run.linesAdded} / −{run.linesRemoved}<small>changed code lines</small></div>
          <div className="split">{run.filesChanged} files touched</div>
        </div>
      </div>
      <div className="health-row triple">
        <Health
          label="Stream"
          health={run.streamHealth || "idle"}
          detail={run.eventCount ? `${run.eventCount} CLI events` : "no CLI events yet"}
        />
        <Health
          label="Tokens"
          health={run.tokenHealth}
          detail={run.tokenNote || (run.lastTokenAt ? ago(run.secondsSinceToken, "token traffic") : "no tokens yet")}
        />
        <Health
          label="Code"
          health={run.codeHealth}
          detail={run.lastCodeAt ? ago(run.secondsSinceCode, "code change") : "no code written yet"}
        />
      </div>
      <div className="live-log-tabs">
        <button className={logMode === "raw" ? undefined : "secondary"} onClick={() => setLogMode("raw")}>Raw stream</button>
        <button className={logMode === "summary" ? undefined : "secondary"} onClick={() => setLogMode("summary")}>Summary</button>
      </div>
      <pre ref={previewRef} className={`log live-preview${logMode === "raw" ? " raw" : ""}`}>{logText}</pre>
    </div>
  );
}

function Health({ label, health, detail }: { label: string; health: string; detail: string }) {
  return (
    <div className="health">
      <span className={`dot ${health}`} />
      <div>
        <strong>{label}</strong>
        <span>{health === "ok" ? "moving" : health === "stale" ? "stalled" : "idle"} · {detail}</span>
      </div>
    </div>
  );
}

function ago(seconds: number | null, noun: string): string {
  if (seconds == null) return `no ${noun} yet`;
  if (seconds < 2) return `${noun} just now`;
  return `last ${noun} ${seconds}s ago`;
}

function waiting(run: LiveRun): boolean {
  return !run.startedAt;
}

function clockCaption(run: LiveRun): { small: string; split: string } {
  if (waiting(run) && !run.paused) return { small: "waiting", split: "agent not started" };
  if (run.paused || run.status === "paused") return { small: "paused", split: "timer frozen" };
  if (run.status === "agent_running") return { small: "agent", split: "elapsed" };
  if (run.status === "evaluating") return { small: "agent", split: "CLI time" };
  return { small: "agent time", split: "CLI wall clock" };
}

function elapsedSeconds(run: LiveRun, now: number, polledAt: string): number {
  if (waiting(run) && !run.paused) return 0;
  const base = run.elapsedSeconds ?? 0;
  if (run.clockRunning && !run.paused) {
    const poll = Date.parse(polledAt);
    if (!Number.isNaN(poll)) {
      return base + Math.max(0, Math.round((now - poll) / 1000));
    }
  }
  return base;
}

function canPause(run: LiveRun): boolean {
  return ["queued", "preparing", "agent_running", "paused", "evaluating"].includes(run.status) || !!run.paused;
}

function formatElapsed(seconds: number, isWaiting = false): string {
  if (isWaiting) return "—";
  const s = Math.max(0, Math.floor(seconds));
  const hours = Math.floor(s / 3600);
  const minutes = Math.floor((s % 3600) / 60);
  const rest = s % 60;
  if (hours > 0) {
    return `${hours}h ${minutes}m`;
  }
  if (minutes > 0) {
    return `${minutes}m ${rest}s`;
  }
  return `${rest}s`;
}

function badge(status: string): string {
  if (status === "succeeded") return "ok";
  if (status === "failed" || status === "infrastructure_error" || status === "timed_out") return "bad";
  if (status === "agent_running") return "busy";
  if (status === "paused") return "warn";
  if (status === "queued" || status === "preparing") return "muted";
  return "warn";
}

function cardTone(status: string): string {
  if (status === "timed_out") return "timed-out";
  if (status === "agent_running") return "working";
  if (status === "paused") return "paused";
  if (status === "queued" || status === "preparing") return "queued";
  if (status === "evaluating") return "busy";
  return "";
}

function progressPct(feed: LiveFeed): string {
  const total = feed.totalCount ?? feed.runs.length;
  const done = feed.completedCount ?? 0;
  if (total <= 0) return "0%";
  return `${Math.min(100, Math.round((done / total) * 100))}%`;
}
