import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { comparisonTitle, getJson, runLabel, type ExperimentRow, type LiveFeed, type RunRow } from "../api";

type Overview = {
  version: string;
  attribution: string;
  totalRuns: number;
  runningRuns: number;
  queuedRuns: number;
  successRate: { successes: number; attempts: number; rate: number | null; exploratory: boolean };
  tokens: { median: number | null; n: number };
  costUsd: { median: number | null; n: number };
  agentTimeMs: { median: number | null; n: number };
  currentJobs: RunRow[];
  backup?: { lastAt?: string | null; dir?: string; retentionDays?: number };
};

export default function OverviewPage() {
  const [data, setData] = useState<Overview | null>(null);
  const [live, setLive] = useState<LiveFeed | null>(null);
  const [experiments, setExperiments] = useState<ExperimentRow[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    async function poll() {
      try {
        const [overview, feed, groups] = await Promise.all([
          getJson<Overview>("/api/stats/overview"),
          getJson<LiveFeed>("/api/live"),
          getJson<ExperimentRow[]>("/api/comparisons").catch(() => [] as ExperimentRow[])
        ]);
        if (!cancelled) {
          setData(overview);
          setLive(feed);
          setExperiments(groups);
          setError(null);
        }
      } catch (e) {
        if (!cancelled) setError(e instanceof Error ? e.message : String(e));
      }
    }
    poll();
    const id = window.setInterval(poll, 5000);
    return () => {
      cancelled = true;
      window.clearInterval(id);
    };
  }, []);

  if (error && !data) return <p className="notice">{error}</p>;
  if (!data) return <p className="lede">Loading overview…</p>;

  const rate = data.successRate.rate == null ? "—" : `${(data.successRate.rate * 100).toFixed(1)}%`;
  const busy = live?.runs.filter((run) => run.active) ?? [];
  return (
    <div>
      <h1>Overview</h1>
      <p className="lede">
        All-time totals. <Link to="/results">Comparisons</Link>
        {" · "}<Link to="/live">Live monitor</Link>
        {data.backup?.lastAt ? ` · DB backup ${data.backup.lastAt}` : " · DB backup pending"}
      </p>
      <div className="grid cards">
        <div className="card"><div className="metric">{data.runningRuns}<small>Runs in progress</small></div></div>
        <div className="card"><div className="metric">{data.queuedRuns}<small>Runs in queue</small></div></div>
        <div className="card"><div className="metric">{data.totalRuns}<small>Total runs</small></div></div>
        <div className="card"><div className="metric">{rate}<small>Success rate · {data.successRate.successes}/{data.successRate.attempts}</small></div></div>
        <div className="card"><div className="metric">{fmt(data.tokens.median)}<small>Median tokens</small></div></div>
        <div className="card"><div className="metric">{fmt(data.costUsd.median)}<small>Median cost (USD)</small></div></div>
        <div className="card"><div className="metric">{fmt(data.agentTimeMs.median)}<small>Median agent time (ms)</small></div></div>
      </div>
      <div className="card" style={{ marginTop: 16 }}>
        <h2>Comparisons</h2>
        {experiments.length === 0 ? <p className="lede">No comparisons yet.</p> : (
          <table>
            <thead>
              <tr><th>Comparison</th><th>Matrix</th><th>Progress</th><th>Passed</th></tr>
            </thead>
            <tbody>
              {experiments.map((experiment) => (
                <tr key={experiment.id}>
                  <td><Link to={`/results/${experiment.id}`}>{comparisonTitle(experiment)}</Link></td>
                  <td>{experiment.summary}</td>
                  <td>{Number(experiment.completed ?? 0)}/{Number(experiment.planned_attempts ?? experiment.run_count ?? 0)}</td>
                  <td>{Number(experiment.successes ?? 0)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
      <div className="card" style={{ marginTop: 16 }}>
        <h2>What is busy</h2>
        {busy.length === 0 ? <p className="lede">No active jobs.</p> : (
          <table>
            <thead>
              <tr>
                <th>Run</th>
                <th>Task</th>
                <th>Doing</th>
                <th>Tokens</th>
                <th>Code</th>
                <th>Health</th>
              </tr>
            </thead>
            <tbody>
              {busy.map((job) => (
                <tr key={job.id}>
                  <td><Link to={`/runs/${job.id}`}>{runLabel(job)}</Link></td>
                  <td>{job.taskTitle} · {job.language} · {job.agent}</td>
                  <td><span className="badge warn">{job.statusLabel}</span><div className="split">{job.activityNote}</div></td>
                  <td>{job.tokensReported ? `${job.inputTokens} in / ${job.outputTokens} out` : "—"}</td>
                  <td>+{job.linesAdded} / −{job.linesRemoved} ({job.filesChanged} files)</td>
                  <td>
                    <span className={`dot ${job.streamHealth || "idle"}`} title="stream" />
                    {" "}
                    <span className={`dot ${job.tokenHealth}`} title="tokens" />
                    {" "}
                    <span className={`dot ${job.codeHealth}`} title="code" />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}

function fmt(value: number | null): string {
  if (value == null) return "—";
  if (Math.abs(value) >= 100) return value.toFixed(0);
  return value.toFixed(2);
}
