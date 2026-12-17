import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { batchTitle, formatUsd, getJson, postJson, runLabel, statusLabel, type LiveRun } from "../api";
import { type WorkEstimate } from "../components/EstimateSummary";
import { parseUnifiedDiff, pathParts, type DiffFile } from "../diff";
import { AgentChip, LanguageChip, ModelChip, TaskChip } from "../tags";

type ToolActivity = {
  kind: "mcp" | "skill";
  source?: string;
  command: string;
  arguments?: string;
  response?: string;
  status: "started" | "completed" | "failed";
  tokens?: { input?: number; output?: number; reasoning?: number };
};

type TimelineEvent = {
  seq: number;
  ts?: string;
  type?: string;
  payload_json?: string;
  readable?: string | null;
  toolActivity?: ToolActivity;
};

type RunDetail = {
  spendEstimate?: { spentUsd: number; total: WorkEstimate; method: NonNullable<LiveRun["estimateMethod"]> };
  id: string;
  status: string;
  task_id: string;
  taskTitle?: string;
  experiment_id?: string;
  experiment_name?: string;
  language: string;
  languageLabel?: string;
  languageKey?: string;
  skillId?: string | null;
  skillName?: string | null;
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
  const activityLog = useRef<HTMLDetailsElement>(null);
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
  const skillId = run.skillId || parameter(run, "skillId");
  const skillName = run.skillName || parameter(run, "skillName") || skillId;
  const mcpName = parameter(run, "mcpDisplayName") || parameter(run, "mcp");
  const toolCalls = activity.flatMap((event) => event.toolActivity ? [event.toolActivity] : []);
  const stdout = run.artifacts.find((item) => item.kind === "agent-stdout");
  const rawEvents = run.artifacts.find((item) => item.kind === "agent-events" && item.available !== false);
  const added = parsed.files.reduce((sum, file) => sum + file.added, 0);
  const removed = parsed.files.reduce((sum, file) => sum + file.removed, 0);
  const active = run.status === "agent_running" || run.status === "evaluating" || run.status === "preparing" || run.status === "queued";

  async function loadArtifact(nextKind: string) {
    setKind(nextKind);
    if (!id) return;
    const artifactKind = nextKind === "raw" ? (rawEvents?.kind ?? (stdout?.available !== false ? stdout?.kind : undefined)) : nextKind;
    if (!artifactKind && nextKind === "raw") {
      setArtifact(run?.events.map((event) => event.payload_json).filter(Boolean).join("\n") || "");
      return;
    }
    if (!artifactKind) return;
    try {
      const response = await fetch(`/api/runs/${id}/artifacts/${artifactKind}`);
      setArtifact(response.ok ? await response.text() : "This artifact could not be opened.");
    } catch {
      setArtifact("This artifact could not be opened.");
    }
  }

  return (
    <div className="run-page">
      <p className="lede"><Link to="/runs">All runs</Link></p>
      <h1 className="run-identity">{runLabel(run)}</h1>
      <p className="live-meta">
        {run.experiment_id && <>
          <Link to={`/batches?batchId=${encodeURIComponent(run.experiment_id)}`}>
            {batchTitle({ batchNumber: run.batchNumber ?? run.batch_number, name: run.experiment_name })}
          </Link>
          {" · "}
        </>}
        {formatDate(run.created_at)}
      </p>
      <div className="row" style={{ gap: 8, marginBottom: 16 }}>
        <TaskChip id={run.task_id} title={run.taskTitle} />
        <LanguageChip id={run.language} label={run.languageLabel?.split(" + ")[0]} />
        <span className={`chip ${skillId && skillId !== "without" ? "run-skill" : "model"}`}>
          {skillId && skillId !== "without" ? `Skill: ${skillName}` :
            parameter(run, "skillState") === "unknown" ? "Skill unrecorded" : "Without skill"}
        </span>
        <span className={`chip ${mcpName ? "run-mcp" : "model"}`}>{mcpName ? `MCP: ${mcpName}` : "Without MCP"}</span>
        <AgentChip id={run.agent} label={run.agentLabel} />
        <ModelChip model={run.modelSnapshot || run.model_snapshot ||
          (!run.model?.trim() || /^(auto|default)$/i.test(run.model.trim()) ? "Model unreported" : run.model)} />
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

      <DevelopmentMetrics run={run} calls={toolCalls} onShowActivity={() => {
        if (activityLog.current) {
          activityLog.current.open = true;
          activityLog.current.scrollIntoView({ block: "nearest" });
        }
      }} />

      <section className="card final-card">
        <h2>Agent’s last message</h2>
        {finalMessage ? (
          <div className="prose">{renderProse(finalMessage)}</div>
        ) : (
          <p className="caption">{active ? "The agent has not finished yet." : "No final message was stored for this run."}</p>
        )}
      </section>

      <section className="card diff-card" key={run.id}>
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
        {parsed.files.slice(0, 3).map((file) => (
          <ChangedFile key={file.path} file={file} startOpen={parsed.files.length === 1} />
        ))}
        {parsed.files.length > 3 && <details className="more-diff-files">
          <summary>Show {parsed.files.length - 3} more {parsed.files.length === 4 ? "file" : "files"}</summary>
          {parsed.files.slice(3).map((file) => <ChangedFile key={file.path} file={file} startOpen={false} />)}
        </details>}
      </section>

      <details className="card log-details" ref={activityLog}>
        <summary>Activity log · {activity.length} steps</summary>
        {activity.length === 0 ? (
          <p className="caption">No readable progress events.</p>
        ) : (
          <div className="activity-log">
            {activity.map((event) => (
              <div key={event.seq} className="activity-row">
                <time>{formatDate(event.ts) || `#${event.seq}`}</time>
                <span>{event.toolActivity ? appendToolActivity(event.readable, event.toolActivity) : event.readable}</span>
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
          {stdout && <button className={kind === stdout.kind ? "compact" : "secondary compact"}
            disabled={stdout.available === false} onClick={() => void loadArtifact(stdout.kind)}>Agent stdout</button>}
          {(rawEvents || (stdout && stdout.available !== false) || run.events.length > 0) && <button
            className={kind === "raw" ? "compact" : "secondary compact"} onClick={() => void loadArtifact("raw")}>
            Raw
          </button>}
          {run.artifacts.filter((item) => item.kind !== "agent-stdout" && item.kind !== "agent-events").map((item) => (
            <button key={item.kind} className={item.kind === kind ? "compact" : "secondary compact"}
              disabled={item.available === false} onClick={() => void loadArtifact(item.kind)}>
              {item.kind}{item.available === false ? " · unavailable" : ""}
            </button>
          ))}
        </div>
        {artifact ? <pre className="log">{artifact}</pre> : null}
      </details>
    </div>
  );
}

function appendToolActivity(readable: string | null | undefined, call: ToolActivity) {
  const tokens = tokenLabels(call.tokens);
  const original = readable || (call.kind === "mcp" ? "mcp_tool_call" : `command_execution · ${call.command}`);
  const details = call.kind === "mcp"
    ? [call.source, call.command + (call.arguments ? `(${call.arguments})` : "")]
    : [call.source ? `Skill: ${call.source}` : "Skill"];
  const response = call.response || (call.status === "started" ? "No completion recorded" : "No text recorded");
  return [original, ...details, `${call.status === "failed" ? "Error" : "Response"}: ${response}`,
    tokens.length ? `Tokens: ${tokens.join(" · ")}` : undefined].filter(Boolean).join(" · ");
}

function tokenLabels(tokens: ToolActivity["tokens"]) {
  return ([[tokens?.input, "in"], [tokens?.output, "out"], [tokens?.reasoning, "reasoning"]] as const)
    .flatMap(([value, name]) => value == null ? [] : [`${value.toLocaleString()} ${name}`]);
}

function parameter(run: RunDetail, key: string) {
  const value = run.inputParameters?.[key];
  return typeof value === "string" && value.trim() ? value.trim() : undefined;
}

function promptToResponseMs(run: RunDetail) {
  if (run.agent !== "codex" || run.live?.clockRunning) return undefined;
  let firstTurn: number | undefined;
  let lastTurn: number | undefined;
  let response: number | undefined;
  for (const event of run.events) {
    const time = Date.parse(event.ts || "");
    if (!Number.isFinite(time)) continue;
    const type = payloadType(event.payload_json);
    if (type === "turn.started") {
      firstTurn ??= time;
      lastTurn = time;
    } else if (type === "turn.completed" || type === "turn.failed") {
      response = time;
    }
  }
  const dispatched = Date.parse(run.live?.startedAt || "");
  const start = Number.isFinite(dispatched) ? dispatched : firstTurn;
  if (start == null || response == null || response < start || (lastTurn != null && response < lastTurn)) return undefined;
  return response - start;
}

function DevelopmentMetrics({ run, calls, onShowActivity }: { run: RunDetail; calls: ToolActivity[]; onShowActivity: () => void }) {
  const metric = (key: string) => run.metrics.find((item) => item.name === key)?.value;
  const tokens = metric("tokens.total") ?? (run.live?.tokensReported ? run.live.totalTokens : undefined);
  const usage = tokenLabels({
    input: metric("tokens.input") ?? undefined, output: metric("tokens.output") ?? undefined,
    reasoning: metric("tokens.reasoning") ?? undefined
  });
  const promptToResponse = promptToResponseMs(run);
  const time = promptToResponse ?? metric("agent.wall_clock_ms") ??
    (run.live?.startedAt ? (run.live.elapsedSeconds ?? 0) * 1000 : undefined);
  const actions = calls.filter((call) => call.kind === "skill").length;
  const mcpCalls = calls.filter((call) => call.kind === "mcp").length;
  const codex = run.agent === "codex";
  const hasTrace = codex && run.events.some((event) => Boolean(payloadType(event.payload_json)));
  return <section className="card">
    <h2>Agent development</h2>
    <div className="row">
      <span>Tokens <strong>{tokens == null ? "—" : tokens.toLocaleString()}</strong>
        {usage.length > 0 && <> ({usage.join(" · ")})</>}</span>
      <span title={promptToResponse != null ? "From prompt dispatch to the last Codex turn response" : "Agent time only, excluding benchmark evaluation"}>
        Development time <strong>{time == null ? "—" : (time / 1000).toLocaleString(undefined, { maximumFractionDigits: 1 }) + " s"}</strong>
      </span>
      <span title="Counts traced skill reads and script calls. Native loads can be absent.">Skill calls: <strong>{hasTrace ? actions : "—"}</strong></span>
      <span title="Counts distinct calls recorded in the Codex trace.">MCP calls: <strong>{hasTrace ? mcpCalls : "—"}</strong></span>
      {run.spendEstimate && <span title={{
        reported: "Provider-reported cost", tokens: "Estimated from recorded token usage and published API rates",
        history: "Estimated from comparable completed runs", elapsed: "Estimated from elapsed agent time and historical cost per second",
        assumption: "Estimate uses starting assumptions", not_started: "The agent had not started"
      }[run.spendEstimate.method]}>
        Est. spend <strong>{formatUsd(run.spendEstimate.spentUsd)}</strong>
      </span>}
      {calls.length > 0 && <button type="button" className="secondary compact" onClick={onShowActivity}>View tool activity</button>}
    </div>
    {codex && calls.length > 0 && !calls.some((call) => call.tokens) && <p className="caption">Per-call token counts are unavailable in this trace.</p>}
  </section>;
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
      {open && <FileDiff file={file} />}
    </details>
  );
}

function FileDiff({ file }: { file: DiffFile }) {
  const [expanded, setExpanded] = useState(false);
  if (file.binary) {
    return <p className="caption" style={{ padding: "0 18px 12px" }}>Binary file changed.</p>;
  }
  if (file.hunks.length === 0) {
    return <p className="caption" style={{ padding: "0 18px 12px" }}>No line-level changes.</p>;
  }
  const previewLines = 4;
  const hiddenLines = file.hunks.reduce((count, hunk) => count + hunk.lines.length, 0) - previewLines;
  let remaining = expanded ? Infinity : previewLines;
  return (
    <>
      <div className="diff-hunks">
        {file.hunks.map((hunk, hunkIndex) => {
          if (remaining <= 0) return null;
          const lines = hunk.lines.slice(0, remaining);
          remaining -= lines.length;
          return (
            <table key={hunkIndex} className="diff-table">
              <thead>
                <tr><th colSpan={3}>{hunk.header}</th></tr>
              </thead>
              <tbody>
                {lines.map((line, index) => (
                  <tr key={index} className={`diff-${line.kind}`}>
                    <td className="ln">{line.oldNo ?? ""}</td>
                    <td className="ln">{line.newNo ?? ""}</td>
                    <td className="diff-code"><code>{line.kind === "add" ? "+" : line.kind === "del" ? "-" : " "}{line.text}</code></td>
                  </tr>
                ))}
              </tbody>
            </table>
          );
        })}
      </div>
      {hiddenLines > 0 && <div className="diff-preview-controls">
        <button type="button" className="secondary compact" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
          {expanded ? "Show fewer lines" : `Show ${hiddenLines} more ${hiddenLines === 1 ? "line" : "lines"}`}
        </button>
      </div>}
    </>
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

function activityRows(run: RunDetail | null, finalMessage: string | null): TimelineEvent[] {
  if (!run) return [];
  const events: TimelineEvent[] = run.timeline && run.timeline.length > 0
    ? run.timeline
    : run.events.map((event) => ({ ...event, readable: null }));
  const rows: TimelineEvent[] = [];
  for (const event of events) {
    if (event.toolActivity) {
      rows.push(event);
      continue;
    }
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
