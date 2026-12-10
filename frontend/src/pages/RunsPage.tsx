import { useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { comparisonTitle, getJson, postJson, runLabel, statusLabel, type ExperimentRow, type RunRow } from "../api";
import { AgentChip, LanguageChip, ModelChip, TaskChip } from "../tags";

export default function RunsPage() {
  const [runs, setRuns] = useState<RunRow[]>([]);
  const [experiments, setExperiments] = useState<ExperimentRow[]>([]);
  const [selected, setSelected] = useState<Record<string, boolean>>({});
  const [includeArchived, setIncludeArchived] = useState(false);
  const [taskId, setTaskId] = useState("");
  const [language, setLanguage] = useState("");
  const [agent, setAgent] = useState("");
  const [groupName, setGroupName] = useState("");
  const [groupDescription, setGroupDescription] = useState("");
  const [existingId, setExistingId] = useState("");
  const [archiveComment, setArchiveComment] = useState("");
  const [panel, setPanel] = useState<null | "new" | "existing" | "archive">(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const query = useMemo(() => {
    const params = new URLSearchParams();
    if (taskId) params.set("taskId", taskId);
    if (language) params.set("language", language);
    if (agent) params.set("agent", agent);
    if (includeArchived) params.set("includeArchived", "true");
    const text = params.toString();
    return text ? `?${text}` : "";
  }, [taskId, language, agent, includeArchived]);

  async function refresh() {
    const [nextRuns, nextExperiments] = await Promise.all([
      getJson<RunRow[]>(`/api/runs${query}`),
      getJson<ExperimentRow[]>("/api/comparisons")
    ]);
    setRuns(nextRuns);
    setExperiments(nextExperiments);
  }

  useEffect(() => {
    refresh().catch((e) => setError(e instanceof Error ? e.message : String(e)));
  }, [query]);

  const ids = Object.keys(selected).filter((id) => selected[id]);
  const noneSelected = ids.length === 0;

  useEffect(() => {
    if (noneSelected) setPanel(null);
  }, [noneSelected]);
  const tasks = unique(runs.map((run) => ({ id: run.task_id, title: run.taskTitle || run.task_id })));
  const languages = unique(runs.map((run) => ({ id: run.languageKey || run.language, title: run.languageLabel || run.language })));
  const agents = unique(runs.map((run) => ({ id: run.agent, title: run.agentLabel || run.agent })));

  function toggle(id: string) {
    setSelected((current) => ({ ...current, [id]: !current[id] }));
  }

  function toggleAll() {
    if (ids.length === runs.length) {
      setSelected({});
      return;
    }
    const next: Record<string, boolean> = {};
    for (const run of runs) next[run.id] = true;
    setSelected(next);
  }

  async function createGroup() {
    setBusy(true);
    setError(null);
    try {
      const created = await postJson<ExperimentRow>("/api/comparisons", {
        name: groupName.trim(),
        description: groupDescription.trim() || undefined,
        runIds: ids
      });
      setSelected({});
      setGroupName("");
      setGroupDescription("");
      setPanel(null);
      window.location.href = `/results/${created.id}`;
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  async function addToExistingWith(comparisonId: string) {
    if (!comparisonId) return;
    setBusy(true);
    setError(null);
    try {
      await postJson(`/api/comparisons/${comparisonId}/runs`, { runIds: ids });
      setSelected({});
      setExistingId("");
      setPanel(null);
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  async function archiveSelected() {
    setBusy(true);
    setError(null);
    try {
      await postJson("/api/runs/archive", { runIds: ids, comment: archiveComment });
      setSelected({});
      setArchiveComment("");
      setPanel(null);
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      <h1>Runs</h1>
      <p className="lede">
        A run keeps the batch it was launched in. Grouping adds runs to a comparison without moving that batch identity. Archive runs that should not count — for example credit or auth failures.
      </p>
      {error && <div className="notice">{error}</div>}
      <div className="row toolbar">
        <select value={taskId} onChange={(e) => setTaskId(e.target.value)}>
          <option value="">All tasks</option>
          {tasks.map((task) => <option key={task.id} value={task.id}>{task.title}</option>)}
        </select>
        <select value={language} onChange={(e) => setLanguage(e.target.value)}>
          <option value="">All languages</option>
          {languages.map((item) => <option key={item.id} value={item.id}>{item.title}</option>)}
        </select>
        <select value={agent} onChange={(e) => setAgent(e.target.value)}>
          <option value="">All agents</option>
          {agents.map((item) => <option key={item.id} value={item.id}>{item.title}</option>)}
        </select>
        <label className="inline">
          <input type="checkbox" checked={includeArchived} onChange={(e) => setIncludeArchived(e.target.checked)} />
          Show archived
        </label>
      </div>
      <div className="card picker-bar">
        <div className="picker-actions">
          <button
            className={panel === "new" ? undefined : "secondary"}
            onClick={() => setPanel(panel === "new" ? null : "new")}
            disabled={busy || noneSelected}
          >
            Add to new comparison
          </button>
          <button
            className={panel === "existing" ? undefined : "secondary"}
            onClick={() => setPanel(panel === "existing" ? null : "existing")}
            disabled={busy || noneSelected}
          >
            Add to existing
          </button>
          <button
            className={panel === "archive" ? "danger" : "secondary"}
            onClick={() => setPanel(panel === "archive" ? null : "archive")}
            disabled={busy || noneSelected}
          >
            Archive
          </button>
          <button
            className="secondary"
            disabled={busy || noneSelected}
            onClick={() => {
              window.location.href = `/performance?${ids.map((id) => `runIds=${encodeURIComponent(id)}`).join("&")}`;
            }}
          >
            Measure performance
          </button>
        </div>
        {panel === "new" && (
          <div className="picker-panel">
            <label>Comparison name
              <input value={groupName} onChange={(e) => setGroupName(e.target.value)} placeholder="Required" autoFocus />
            </label>
            <label>Description (optional)
              <textarea
                value={groupDescription}
                onChange={(e) => setGroupDescription(e.target.value)}
                placeholder="Why this comparison exists"
              />
            </label>
            <button onClick={createGroup} disabled={busy || noneSelected || !groupName.trim()}>Create comparison</button>
          </div>
        )}
        {panel === "existing" && (
          <div className="picker-panel">
            <label>Comparison
              <select
                value={existingId}
                autoFocus
                onChange={(e) => {
                  const id = e.target.value;
                  setExistingId(id);
                  if (id) addToExistingWith(id);
                }}
              >
                <option value="">Choose a comparison…</option>
                {experiments.map((experiment) => (
                  <option key={experiment.id} value={experiment.id}>{comparisonTitle(experiment)}</option>
                ))}
              </select>
            </label>
          </div>
        )}
        {panel === "archive" && (
          <div className="picker-panel">
            <label>Archive comment
              <input
                value={archiveComment}
                onChange={(e) => setArchiveComment(e.target.value)}
                placeholder="Optional, e.g. no credits"
                autoFocus
              />
            </label>
            <button className="danger" onClick={archiveSelected} disabled={busy || noneSelected}>Confirm archive</button>
          </div>
        )}
      </div>
      <div className="card">
        <table>
          <thead>
            <tr>
              <th>
                <input type="checkbox" checked={runs.length > 0 && ids.length === runs.length} onChange={toggleAll} />
                {ids.length > 0 ? <span className="select-count">{ids.length}</span> : null}
              </th>
              <th>Run</th>
              <th>Task</th>
              <th>Language</th>
              <th>Agent / model</th>
              <th>Status</th>
              <th>Note</th>
            </tr>
          </thead>
          <tbody>
            {runs.map((run) => (
              <tr key={run.id} className={run.archived ? "archived-row" : ""}>
                <td><input type="checkbox" checked={!!selected[run.id]} onChange={() => toggle(run.id)} /></td>
                <td>
                  <Link to={`/runs/${run.id}`}>{runLabel(run)}</Link>
                  <div className="split">{formatDate(run.created_at)}</div>
                </td>
                <td><TaskChip id={run.task_id} title={run.taskTitle} /></td>
                <td><LanguageChip id={run.languageKey || run.language} label={run.languageLabel} /></td>
                <td>
                  <AgentChip id={run.agent} label={run.agentLabel} />
                  {" "}
                  <ModelChip model={run.modelSnapshot || run.model_snapshot || run.model} />
                </td>
                <td>
                  <span className={`badge ${badge(run.status)}`}>{run.status === "invalid" ? "Invalid run" : statusLabel(run.status)}</span>
                  {run.archived ? <div className="split">archived</div> : null}
                </td>
                <td className="note-cell">
                  {run.status === "invalid" ? <div>Invalid run: {run.invalid_reason || run.error || "unusable"}</div> : null}
                  {run.archive_comment ? <div className="split">{run.archive_comment}</div> : null}
                  {run.status !== "invalid" && run.error ? <div className="split">{run.error}</div> : null}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {runs.length === 0 && <p className="lede">No runs match these filters.</p>}
      </div>
    </div>
  );
}

function unique(items: Array<{ id: string; title: string }>): Array<{ id: string; title: string }> {
  const seen = new Map<string, string>();
  for (const item of items) {
    if (item.id && !seen.has(item.id)) seen.set(item.id, item.title);
  }
  return Array.from(seen.entries()).map(([id, title]) => ({ id, title }));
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
