import { useEffect, useMemo, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { getJson, postJson, runLabel, statusLabel, type LiveRun } from "../api";
import { parseUnifiedDiff, pathParts, type DiffFile } from "../diff";
import { AgentChip, LanguageChip, ModelChip, TaskChip } from "../tags";

type TimelineEvent = {
  seq: number;
  ts?: string;
  type?: string;
  payload_json?: string;
  readable?: string | null;
};

type RunDetail = {
  id: string;
  status: string;
  task_id: string;
  taskTitle?: string;
  experiment_id?: string;
  language: string;
  languageLabel?: string;
  languageKey?: string;
  agent: string;
  agentLabel?: string;
  model?: string;
  modelSnapshot?: string;
  model_snapshot?: string;
  config_json?: string;
  inputParameters?: Record<string, unknown>;
  executionProvenance?: Record<string, unknown>;
  prompt_text?: string;
  error?: string;
  invalid_reason?: string;
  archived?: boolean | number;
  archive_comment?: string;
  created_at?: string;
  metrics: Array<{ name: string; value: number | null; unit: string; source: string }>;
  events: TimelineEvent[];
  timeline?: TimelineEvent[];
  artifacts: Array<{ kind: string; path: string; bytes?: number; available?: boolean }>;
  live?: LiveRun;
  finalMessage?: string | null;
  runLabel?: string;
  run_number?: number;
  runNumber?: number;
  batch_number?: number;
  batchNumber?: number;
  batch_run_number?: number;
  batchRunNumber?: number;
};

export default function RunPage() {
  const { id } = useParams();
  const [run, setRun] = useState<RunDetail | null>(null);
  const [diffText, setDiffText] = useState("");
  const [diffReady, setDiffReady] = useState(false);
  const [artifact, setArtifact] = useState("");
  const [kind, setKind] = useState("");
  const [archiveComment, setArchiveComment] = useState("");

  function refresh() {
    if (!id) return;
    getJson<RunDetail>(`/api/runs/${id}`).then(setRun);
  }

  useEffect(() => {
    refresh();
    const timer = window.setInterval(refresh, 5000);
    return () => window.clearInterval(timer);
  }, [id]);

  const hasDiff = Boolean(run?.artifacts.some((item) => item.kind === "diff"));
  useEffect(() => {
    if (!id || !hasDiff) {
      setDiffReady(!run ? false : !hasDiff);
      if (run && !hasDiff) setDiffText("");
      return;
    }
    let cancelled = false;
    fetch(`/api/runs/${id}/artifacts/diff`)
      .then((response) => response.text())
      .then((text) => {
        if (cancelled) return;
        setDiffText(text);
        setDiffReady(true);
      });
    return () => {
      cancelled = true;
    };
  }, [id, hasDiff, run?.id]);

  const parsed = useMemo(() => parseUnifiedDiff(diffText), [diffText]);
  const finalMessage = run ? finalMessageOf(run) : null;
  const activity = useMemo(() => activityRows(run, finalMessage), [run, finalMessage]);

  if (!run) return <p className="lede">Loading run…</p>;

  const archived = Boolean(run.archived);
  const added = parsed.files.reduce((sum, file) => sum + file.added, 0);
  const removed = parsed.files.reduce((sum, file) => sum + file.removed, 0);
  const active = run.status === "agent_running" || run.status === "evaluating" || run.status === "preparing" || run.status === "queued";

  async function loadArtifact(nextKind: string) {
    setKind(nextKind);
    if (!id) return;
    const response = await fetch(`/api/runs/${id}/artifacts/${nextKind}`);
    setArtifact(await response.text());
  }

  return (
    <div className="run-page">
      <p className="lede"><Link to="/runs">All runs</Link></p>
      <h1 className="run-identity">{runLabel(run)}</h1>
      <p className="live-meta">{formatDate(run.created_at)}</p>
      <div className="row" style={{ gap: 8, marginBottom: 16 }}>
        <TaskChip id={run.task_id} title={run.taskTitle} />
        <LanguageChip id={run.languageKey || run.language} label={run.languageLabel} />
        <AgentChip id={run.agent} label={run.agentLabel} />
        <ModelChip model={run.modelSnapshot || run.model_snapshot || run.model} />
        <span className={`badge ${badge(run.status)}`}>
          {run.status === "invalid" ? "Invalid run" : statusLabel(run.status)}
        </span>
        {run.experiment_id ? <Link to={`/live?batchId=${run.experiment_id}`}>Watch batch</Link> : null}
        <Link to={`/performance?runId=${run.id}`}>Measure performance</Link>
      </div>
      {run.status === "invalid" && (
        <div className="notice">Invalid run: {run.invalid_reason || run.error || "unusable attempt"}</div>
      )}
      {run.status !== "invalid" && run.error && <div className="notice">{run.error}</div>}
      {archived && <div className="notice">Archived{run.archive_comment ? ` — ${run.archive_comment}` : ""}</div>}

      {active && run.live && (
        <div className="card" style={{ marginBottom: 16 }}>
          <h2>{run.live.statusLabel}</h2>
          <p className="activity">{run.live.activityNote}</p>
        </div>
      )}

      <section className="card final-card">
        <h2>Agent’s last message</h2>
        {finalMessage ? (
          <div className="prose">{renderProse(finalMessage)}</div>
        ) : (
          <p className="caption">{active ? "The agent has not finished yet." : "No final message was stored for this run."}</p>
        )}
      </section>

      <section className="card diff-card">
        <div className="section-head tight">
          <h2>Files changed</h2>
          <span className="caption" style={{ margin: 0 }}>
            {!diffReady
              ? "Loading…"
              : parsed.files.length === 0
                ? "No source files changed."
                : `${parsed.files.length} file${parsed.files.length === 1 ? "" : "s"} · +${added} / −${removed}${parsed.hidden ? ` · ${parsed.hidden} generated files hidden` : ""}`}
          </span>
        </div>
        {parsed.files.map((file) => (
          <ChangedFile key={file.path} file={file} startOpen={parsed.files.length <= 6} />
        ))}
      </section>

      <details className="card log-details">
        <summary>Activity log · {activity.length} steps</summary>
        {activity.length === 0 ? (
          <p className="caption">No readable progress events.</p>
        ) : (
          <div className="activity-log">
            {activity.map((event) => (
              <div key={event.seq} className="activity-row">
                <time>{formatDate(event.ts) || `#${event.seq}`}</time>
                <span>{event.readable}</span>
              </div>
            ))}
          </div>
        )}
      </details>

      <div className="row toolbar">
        <button className="secondary" onClick={() => id && postJson(`/api/runs/${id}/reevaluate`).then(() => refresh())}>Re-evaluate stored solution</button>
        {archived ? (
          <button className="secondary" onClick={() => id && postJson(`/api/runs/${id}/unarchive`).then(() => refresh())}>Unarchive</button>
        ) : (
          <>
            <input value={archiveComment} onChange={(e) => setArchiveComment(e.target.value)} placeholder="Archive comment, e.g. no credits" />
            <button className="danger" onClick={() => id && postJson(`/api/runs/${id}/archive`, { comment: archiveComment }).then(() => refresh())}>Archive this run</button>
          </>
        )}
      </div>

      {run.executionProvenance && <details className="card log-details">
        <summary>Execution provenance</summary>
        <pre>{JSON.stringify(run.executionProvenance, null, 2)}</pre>
      </details>}
      <details className="card log-details">
        <summary>Prompt, metrics and artifacts</summary>
        <div className="grid two">
          <div>
            <h3>Prompt</h3>
            <pre>{run.prompt_text}</pre>
            <h3>Configuration</h3>
            <pre>{run.inputParameters ? JSON.stringify(run.inputParameters, null, 2) : pretty(run.config_json)}</pre>
          </div>
          <div>
            <h3>Metrics</h3>
            <table>
              <thead><tr><th>Name</th><th>Value</th><th>Source</th></tr></thead>
              <tbody>
                {run.metrics.map((metric) => (
                  <tr key={metric.name}>
                    <td>{metric.name}</td>
                    <td>{metric.value ?? "null"} {metric.unit || ""}</td>
                    <td>{metric.source}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
        <h3>Stored artifacts</h3>
        <div className="row toolbar">
          {run.artifacts.map((item) => (
            <button key={item.kind} className={item.kind === kind ? "" : "secondary"}
              disabled={item.available === false} onClick={() => loadArtifact(item.kind)}>
              {item.kind}{item.available === false ? " · unavailable" : ""}
            </button>
          ))}
        </div>
        {artifact ? <pre className="log">{artifact}</pre> : null}
      </details>
    </div>
  );
}

function ChangedFile({ file, startOpen }: { file: DiffFile; startOpen: boolean }) {
  const [open, setOpen] = useState(startOpen);
  const parts = pathParts(file.path);
  return (
    <details
      className="diff-file"
      open={open}
      onToggle={(event) => setOpen((event.currentTarget as HTMLDetailsElement).open)}
    >
      <summary>
        <span className="diff-file-path">
          {parts.dir ? <span className="diff-file-dir">{parts.dir}</span> : null}
          <strong>{parts.name}</strong>
        </span>
        <span className="diff-file-stat"><em>+{file.added}</em> <i>−{file.removed}</i></span>
      </summary>
      <FileDiff file={file} />
    </details>
  );
}

function FileDiff({ file }: { file: DiffFile }) {
  if (file.binary) {
    return <p className="caption" style={{ padding: "0 18px 12px" }}>Binary file changed.</p>;
  }
  if (file.hunks.length === 0) {
    return <p className="caption" style={{ padding: "0 18px 12px" }}>No line-level changes.</p>;
  }
  return (
    <div className="diff-hunks">
      {file.hunks.map((hunk) => (
        <table key={hunk.header} className="diff-table">
          <thead>
            <tr><th colSpan={3}>{hunk.header}</th></tr>
          </thead>
          <tbody>
            {hunk.lines.map((line, index) => (
              <tr key={`${hunk.header}-${index}`} className={`diff-${line.kind}`}>
                <td className="ln">{line.oldNo ?? ""}</td>
                <td className="ln">{line.newNo ?? ""}</td>
                <td className="diff-code"><code>{line.kind === "add" ? "+" : line.kind === "del" ? "-" : " "}{line.text}</code></td>
              </tr>
            ))}
          </tbody>
        </table>
      ))}
    </div>
  );
}

function finalMessageOf(run: RunDetail): string | null {
  if (run.finalMessage && run.finalMessage.trim()) return run.finalMessage;
  const events = run.events || [];
  for (let i = events.length - 1; i >= 0; i--) {
    const payload = events[i].payload_json;
    if (!payload) continue;
    try {
      const node = JSON.parse(payload) as { type?: string; result?: unknown; error?: { message?: string } };
      if (node.type === "result") {
        if (typeof node.result === "string" && node.result.trim()) return node.result;
        if (node.error?.message) return node.error.message;
      }
    } catch {
      // skip malformed event lines
    }
  }
  return null;
}

function activityRows(run: RunDetail | null, finalMessage: string | null): Array<{ seq: number; ts?: string; readable: string }> {
  if (!run) return [];
  const events: TimelineEvent[] = run.timeline && run.timeline.length > 0
    ? run.timeline
    : run.events.map((event) => ({ ...event, readable: null }));
  const rows: Array<{ seq: number; ts?: string; readable: string }> = [];
  for (const event of events) {
    const kind = payloadType(event.payload_json);
    if (kind === "result" || kind === "init" || kind === "system" || kind === "user") continue;
    const readable = (event.readable || "").trim();
    if (!readable || readable.startsWith("{")) continue;
    if (finalMessage && (finalMessage.startsWith(readable.replace(/…$/, "")) || readable.startsWith(finalMessage.slice(0, 80)))) continue;
    rows.push({ seq: event.seq, ts: event.ts, readable });
  }
  return rows;
}

function payloadType(payload?: string): string {
  if (!payload) return "";
  try {
    return String((JSON.parse(payload) as { type?: string }).type || "");
  } catch {
    return "";
  }
}

function renderProse(text: string) {
  return text.split(/\n{2,}/).map((block, index) => {
    const lines = block.split("\n");
    const listStart = lines.findIndex((line) => /^\s*[-*]\s+/.test(line));
    if (listStart >= 0) {
      const intro = lines.slice(0, listStart).join("\n").trim();
      const items = lines.slice(listStart).filter((line) => /^\s*[-*]\s+/.test(line));
      return (
        <div key={index}>
          {intro ? <p>{inline(intro)}</p> : null}
          <ul>
            {items.map((line, i) => <li key={i}>{inline(line.replace(/^\s*[-*]\s+/, ""))}</li>)}
          </ul>
        </div>
      );
    }
    return <p key={index}>{lines.map((line, i) => <span key={i}>{inline(line)}{i < lines.length - 1 ? <br /> : null}</span>)}</p>;
  });
}

function inline(text: string) {
  const parts = text.split(/(`[^`]+`|\*\*[^*]+\*\*)/g);
  return parts.map((part, index) => {
    if (part.startsWith("`") && part.endsWith("`")) return <code key={index}>{part.slice(1, -1)}</code>;
    if (part.startsWith("**") && part.endsWith("**")) return <strong key={index}>{part.slice(2, -2)}</strong>;
    return part;
  });
}

function pretty(value?: string): string {
  if (!value) return "";
  try {
    return JSON.stringify(JSON.parse(value), null, 2);
  } catch {
    return value;
  }
}

function formatDate(value?: string): string {
  if (!value) return "";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString();
}

function badge(status: string): string {
  if (status === "succeeded") return "ok";
  if (status === "invalid") return "muted";
  if (status === "failed" || status === "infrastructure_error" || status === "timed_out") return "bad";
  return "warn";
}
