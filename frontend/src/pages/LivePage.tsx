import { useEffect, useRef, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { batchTitle, formatUsd, getJson, postJson, runLabel, type ExperimentRow, type LiveFeed, type LiveRun } from "../api";
import { shortAgent } from "../tags";

export default function LivePage() {
  const [params] = useSearchParams();
  const batchId = params.get("batchId") || params.get("experimentId");
  const [feed, setFeed] = useState<LiveFeed | null>(null);
  const [batch, setBatch] = useState<ExperimentRow | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [now, setNow] = useState(() => Date.now());
  const watching = (feed?.activeCount ?? 0) > 0;

  useEffect(() => {
    if (!watching) {
      return;
    }
    const id = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [watching]);

  useEffect(() => {
    if (!batchId) {
      setBatch(null);
      return;
    }
    getJson<ExperimentRow>(`/api/experiments/${batchId}`).then(setBatch).catch(() => setBatch(null));
  }, [batchId]);

  useEffect(() => {
    let cancelled = false;
    async function poll() {
      try {
        const path = batchId ? `/api/live?batchId=${encodeURIComponent(batchId)}` : "/api/live";
        const next = await getJson<LiveFeed>(path);
        if (!cancelled) {
          setFeed(next);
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

  return (
    <div>
      <h1>{batch ? batchTitle(batch) : "Live monitor"}</h1>
      <p className="lede">
        {batch ? <>{[batch.description, batch.summary].filter(Boolean).join(" ")} </> : null}
        {new Date(feed.polledAt).toLocaleTimeString()} · {feed.activeCount} busy{feed.staleCount ? ` · ${feed.staleCount} stale` : ""}
      </p>
      {batch ? (
        <div className="live-summary">
          <div>
            <div className="metric">{formatUsd(feed.estimatedCostUsd)}<small>est. money spent</small></div>
            {feed.unpricedRuns ? (
              <div className="split">{feed.unpricedRuns} not priced</div>
            ) : null}
          </div>
          <div className="live-progress">
            <div className="metric">{feed.completedCount ?? 0}/{feed.totalCount ?? feed.runs.length}<small>finished</small></div>
            <div className="progress-track" aria-label="Batch progress">
              <div className="progress-fill" style={{ width: progressPct(feed) }} />
            </div>
            {batchId && (batch.status === "running" || batch.status === "paused" || (feed.activeCount ?? 0) > 0) ? (
              <div className="live-actions" style={{ marginTop: 10 }}>
                <button
                  className="secondary compact"
                  onClick={() => postJson(`/api/experiments/${batchId}/${batch.status === "paused" ? "resume" : "pause"}`, {})
                    .then(() => getJson<ExperimentRow>(`/api/experiments/${batchId}`).then(setBatch))
                    .catch((e) => setError(e instanceof Error ? e.message : String(e)))}
                >
                  {batch.status === "paused" ? "Resume batch" : "Pause batch"}
                </button>
                <button
                  className="secondary compact"
                  onClick={() => postJson(`/api/experiments/${batchId}/stop`, {})
                    .then(() => getJson<ExperimentRow>(`/api/experiments/${batchId}`).then(setBatch))
                    .catch((e) => setError(e instanceof Error ? e.message : String(e)))}
                >
                  Cancel batch
                </button>
              </div>
            ) : null}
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
          <div className="live-actions">
            {canPause(run) ? (
              <>
                <button
                  className="secondary compact"
                  onClick={() => postJson(`/api/runs/${run.id}/${run.paused || run.status === "paused" ? "resume" : "pause"}`, {})
                    .catch((e) => onError(e instanceof Error ? e.message : String(e)))}
                >
                  {run.paused || run.status === "paused" ? "Resume agent" : "Pause agent"}
                </button>
                <button
                  className="secondary compact"
                  onClick={() => postJson(`/api/runs/${run.id}/stop`, {})
                    .catch((e) => onError(e instanceof Error ? e.message : String(e)))}
                >
                  Cancel run
                </button>
              </>
            ) : null}
            <span className={`badge ${badge(run.status)}`}>{run.statusLabel}</span>
          </div>
        </div>
        <p className="live-meta">
          {runLabel(run)} · attempt {run.attempt} · {run.languageLabel || run.language} · {shortAgent(run.agent)} ·{" "}
          <Link to={`/runs/${run.id}`}>open</Link>
        </p>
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
          <div className="metric">{formatUsd(run.estimatedCostUsd)}<small>est. spend</small></div>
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
