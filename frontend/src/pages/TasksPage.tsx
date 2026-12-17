import { useEffect, useMemo, useState } from "react";
import { getJson, postJson, putJson, type TaskDetail, type TaskFile, type TaskSummary } from "../api";
import { formatAgentTime } from "../components/EstimateSummary";

import { taskCategories as CATEGORIES } from "../taskCategories";

export default function TasksPage() {
  const [tasks, setTasks] = useState<TaskSummary[]>([]);
  const [selected, setSelected] = useState<string | null>(null);
  const [detail, setDetail] = useState<TaskDetail | null>(null);
  const [file, setFile] = useState<TaskFile | null>(null);
  const [draft, setDraft] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [adding, setAdding] = useState(false);
  const [create, setCreate] = useState({
    id: "",
    title: "",
    summary: "",
    family: "",
    category: "bug_fix",
    version: "1.0.0",
    cloneFrom: ""
  });

  async function refreshList(selectId?: string) {
    const rows = await getJson<TaskSummary[]>("/api/tasks?includeExpectedTime=true");
    setTasks(rows);
    const next = selectId || selected || rows[0]?.id || null;
    setSelected(next);
    return next;
  }

  useEffect(() => {
    refreshList().catch((e) => setError(e instanceof Error ? e.message : String(e)));
  }, []);

  useEffect(() => {
    let cancelled = false;
    if (!selected) {
      setDetail(null);
      setFile(null);
      return;
    }
    setError(null);
    getJson<TaskDetail>(`/api/tasks/${selected}`)
      .then((next) => {
        if (cancelled) return;
        setDetail(next);
        const preferred = next.tree?.find((node) => node.path === "prompt.md")?.path
          || next.tree?.find((node) => node.path === "task.json")?.path
          || next.tree?.[0]?.path;
        if (preferred) {
          openFile(next.id, preferred);
        } else {
          setFile(null);
        }
      })
      .catch((e) => {
        if (!cancelled) setError(e instanceof Error ? e.message : String(e));
      });
    return () => {
      cancelled = true;
    };
  }, [selected]);

  async function openFile(taskId: string, path: string) {
    setBusy("file");
    setError(null);
    try {
      const next = await getJson<TaskFile>(`/api/tasks/${taskId}/file?path=${encodeURIComponent(path)}`);
      setFile(next);
      setDraft(next.content ?? "");
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(null);
    }
  }

  async function saveFile() {
    if (!selected || !file || file.binary) return;
    setBusy("save");
    setError(null);
    try {
      const next = await putJson<TaskFile>(`/api/tasks/${selected}/file`, { path: file.path, content: draft });
      setFile(next);
      setDraft(next.content ?? "");
      setNotice("Saved " + next.path);
      if (["task.json", "prompt.md", "spec.md"].includes(next.name)) {
        const refreshed = await getJson<TaskDetail>(`/api/tasks/${selected}`);
        setDetail(refreshed);
        await refreshList(refreshed.id);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(null);
    }
  }

  async function addTask() {
    setBusy("create");
    setError(null);
    try {
      const created = await postJson<TaskDetail>("/api/tasks", create);
      setAdding(false);
      setCreate({ id: "", title: "", summary: "", family: "", category: "bug_fix", version: "1.0.0", cloneFrom: "" });
      await refreshList(created.id);
      setNotice("Created " + created.id);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(null);
    }
  }

  const dirty = file && !file.binary && draft !== (file.content ?? "");
  const groupedTree = useMemo(() => detail?.tree ?? [], [detail]);
  const selectedTime = tasks.find((task) => task.id === detail?.id)?.expectedTime;

  return (
    <div>
      <h1>Tasks</h1>
      <p className="lede">
        Inspect prompts, specs, and each language tree. Hidden tests stay in <code>hidden/</code> and are copied in only at evaluation.
        Add a task by cloning an existing one, then edit files here.
      </p>
      {error && <div className="notice">{error}</div>}
      {notice && <div className="notice ok">{notice}</div>}
      <div className="workspace-layout">
        <div className="card">
          <div className="agent-head">
            <h2>Catalog</h2>
            <button className="secondary" onClick={() => setAdding((value) => !value)}>{adding ? "Cancel" : "Add task"}</button>
          </div>
          {adding && (
            <div className="param-grid" style={{ marginBottom: 16 }}>
              <label>
                Clone from
                <select value={create.cloneFrom} onChange={(e) => setCreate((current) => ({ ...current, cloneFrom: e.target.value }))}>
                  <option value="">Select a task…</option>
                  {tasks.map((task) => (
                    <option key={task.id} value={task.id}>{task.title}</option>
                  ))}
                </select>
              </label>
              <label>
                Id
                <input value={create.id} onChange={(e) => setCreate((current) => ({ ...current, id: e.target.value }))} placeholder="my-new-task" />
              </label>
              <label className="span-2">
                Title
                <input value={create.title} onChange={(e) => setCreate((current) => ({ ...current, title: e.target.value }))} />
              </label>
              <label className="span-2">
                Summary
                <textarea value={create.summary} onChange={(e) => setCreate((current) => ({ ...current, summary: e.target.value }))} />
              </label>
              <label>
                Family
                <input value={create.family} onChange={(e) => setCreate((current) => ({ ...current, family: e.target.value }))} placeholder="defaults to id" />
              </label>
              <label>
                Category
                <select value={create.category} onChange={(e) => setCreate((current) => ({ ...current, category: e.target.value }))}>
                  {CATEGORIES.map((category) => (
                    <option key={category.id} value={category.id}>{category.label}</option>
                  ))}
                </select>
              </label>
              <div className="row span-2">
                <button disabled={busy !== null || !create.id || !create.cloneFrom} onClick={addTask}>
                  {busy === "create" ? "Creating…" : "Create task"}
                </button>
              </div>
            </div>
          )}
          <div className="task-list">
            {tasks.map((task) => (
              <button
                key={task.id}
                className={`task-pick ${task.id === selected ? "active" : ""}`}
                onClick={() => setSelected(task.id)}
              >
                <strong>{task.title}</strong>
                <span className="badge">{task.categoryLabel}</span>
                <div className="split">{task.id} · {task.languages.join(", ")} · {task.hasPerformance ? "Performance harness present" : "No performance harness"}</div>
                <TaskTime estimate={task.expectedTime} className="split" />
              </button>
            ))}
          </div>
        </div>
        <div className="card">
          {!detail ? (
            <p className="lede">Select a task.</p>
          ) : (
            <>
              <div className="agent-head">
                <h2>{detail.title}</h2>
                <span className="badge">{detail.categoryLabel}</span>
              </div>
              <p>{detail.summary}</p>
              <p className="lede">{detail.id} · family {detail.family} · v{detail.version}</p>
              <TaskTime estimate={selectedTime} className="lede" />
              {detail.languageSpecs && (
                <div className="lang-commands">
                  {Object.values(detail.languageSpecs).map((spec) => (
                    <div key={spec.id}>
                      <strong>{spec.label}</strong>
                      <div className="split">
                        {spec.buildCommand ? `build: ${spec.buildCommand}` : "no build"}
                        {" · "}
                        test: {spec.testCommand}
                      </div>
                      <div className="split">{spec.performanceCommand ? <>Performance harness · <code>{spec.performanceCommand}</code></>
                        : "No performance harness configured"}</div>
                    </div>
                  ))}
                </div>
              )}
              <p className="hint">A task needs a benchmark entry point and a <code>performanceCommand</code> in
                <code> task.json</code> for each language you want to measure.</p>
              <div className="file-split">
                <div>
                  <div className="guide-label">Files</div>
                  <div className="file-tree">
                    {groupedTree.map((node) => (
                      <button
                        key={node.path}
                        className={file?.path === node.path ? "active" : ""}
                        onClick={() => openFile(detail.id, node.path)}
                      >
                        {node.path}
                      </button>
                    ))}
                  </div>
                </div>
                <div>
                  <div className="agent-head">
                    <div className="guide-label" style={{ margin: 0 }}>{file?.path || "No file"}</div>
                    {file && !file.binary && (
                      <button disabled={busy !== null || !dirty} onClick={saveFile}>
                        {busy === "save" ? "Saving…" : dirty ? "Save file" : "Saved"}
                      </button>
                    )}
                  </div>
                  {file?.binary ? (
                    <p className="lede">{file.note || "Binary file"}</p>
                  ) : (
                    <textarea
                      className="file-editor"
                      value={draft}
                      onChange={(e) => setDraft(e.target.value)}
                      disabled={!file}
                    />
                  )}
                </div>
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}

function TaskTime({ estimate, className }: { estimate: TaskSummary["expectedTime"]; className: string }) {
  if (!estimate) return null;
  const label = {
    task: "this task",
    category: "same category",
    all: "across tasks"
  };
  const basis = estimate.scope === "assumption" ? "default estimate"
    : `n=${estimate.sampleCount} · ${label[estimate.scope]}`;
  return <div className={className}>Expected agent time {formatAgentTime(estimate.agentSeconds)} · {basis}
    {estimate.fromTimeouts && " · 1.5× timed-out runs"}</div>;
}
