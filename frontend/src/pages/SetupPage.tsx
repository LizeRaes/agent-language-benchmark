import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { getJson, postJson, type AgentStatus, type TaskSummary } from "../api";

const LANGUAGES = [
  { id: "java", label: "Java" },
  { id: "python", label: "Python" },
  { id: "typescript", label: "TypeScript" }
];

export default function SetupPage() {
  const navigate = useNavigate();
  const [tasks, setTasks] = useState<TaskSummary[]>([]);
  const [agents, setAgents] = useState<AgentStatus[]>([]);
  const [taskIds, setTaskIds] = useState<string[]>([]);
  const [languages, setLanguages] = useState<string[]>(["java"]);
  const [agentIds, setAgentIds] = useState<string[]>([]);
  const [models, setModels] = useState("");
  const [repeatsText, setRepeatsText] = useState("1");
  const [concurrencyText, setConcurrencyText] = useState("1");
  const [minutesText, setMinutesText] = useState("20");
  const [batchMinutesText, setBatchMinutesText] = useState("");
  const [measureApp, setMeasureApp] = useState(true);
  const [perfTracks, setPerfTracks] = useState<string[]>(["out_of_the_box"]);
  const [warmupText, setWarmupText] = useState("");
  const [measuredText, setMeasuredText] = useState("");
  const [forksText, setForksText] = useState("3");
  const [workloadSize, setWorkloadSize] = useState(1_000_000);
  const [optimizeBudgetText, setOptimizeBudgetText] = useState("5");
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    getJson<TaskSummary[]>("/api/tasks").then(setTasks).catch((e) => setError(e instanceof Error ? e.message : String(e)));
    getJson<AgentStatus[]>("/api/agents/status").then(setAgents).catch((e) => setError(e instanceof Error ? e.message : String(e)));
  }, []);

  const repetitions = parseCount(repeatsText, 1);
  const concurrency = parseCount(concurrencyText, 1);
  const timeoutMinutes = parseCount(minutesText, 20);
  const batchTimeoutMinutes = parseOptionalCount(batchMinutesText);
  const warmupIterations = parseOptionalCount(warmupText);
  const measuredIterations = parseOptionalCount(measuredText);
  const performanceForks = parseCount(forksText, 3);
  const optimizeBudgetMinutes = parseCount(optimizeBudgetText, 5);
  const modelList = models.split(",").map((s) => s.trim()).filter(Boolean);
  const agentPasses = measureApp && perfTracks.includes("agent_optimized")
    ? (perfTracks.includes("out_of_the_box") || perfTracks.includes("optimized_runtime") ? 2 : 1)
    : 1;

  const planned = useMemo(() => {
    const selectedTasks = tasks.filter((task) => taskIds.includes(task.id));
    const modelCount = Math.max(1, modelList.length);
    let total = 0;
    for (const task of selectedTasks) {
      const langs = languages.filter((language) => task.languages.includes(language));
      total += langs.length * agentIds.length * modelCount * repetitions * agentPasses;
    }
    return total;
  }, [tasks, taskIds, languages, agentIds, modelList.length, repetitions, agentPasses]);

  const selectedPerfDefaults = useMemo(() => {
    const selected = tasks.filter((task) => taskIds.includes(task.id) && task.performance);
    if (selected.length === 0) {
      return { warmup: 10, measured: 30 };
    }
    return {
      warmup: selected[0].performance?.warmupIterations ?? 10,
      measured: selected[0].performance?.measuredIterations ?? 30
    };
  }, [tasks, taskIds]);

  const canLaunch = taskIds.length > 0 && languages.length > 0 && agentIds.length > 0 && planned > 0 && !busy;

  const body = () => ({
    taskIds,
    languages,
    agents: agentIds,
    models: modelList,
    toolingProfiles: ["baseline"],
    repetitions,
    concurrency,
    timeout: `PT${timeoutMinutes}M`,
    batchTimeout: batchTimeoutMinutes ? `PT${batchTimeoutMinutes}M` : undefined,
    runAll: false,
    name: name.trim() || undefined,
    description: description.trim() || undefined,
    performance: {
      enabled: measureApp,
      tracks: perfTracks,
      warmupIterations,
      measuredIterations,
      forks: performanceForks,
      workloadSize,
      optimizeBudgetMinutes
    }
  });

  async function launch() {
    if (!canLaunch) return;
    setBusy(true);
    setError(null);
    try {
      const started = await postJson<{ experimentId: string; batchId?: string }>("/api/experiments/run", body());
      navigate(`/live?batchId=${started.batchId || started.experimentId}`);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  function selectReadyAgents() {
    setAgentIds(agents.filter((agent) => agent.readiness === "installed_authenticated").map((agent) => agent.agent));
  }

  return (
    <div className="launch">
      <h1>Select parameters for running a batch</h1>
      <p className="lede">
        Choose tasks, languages, and agents, type how many times to repeat the matrix, then launch.
        Each combination is an independent run. Agents need an API key in the environment (or <code>.env</code>) or a CLI login — see{" "}
        <Link to="/agents">Agents</Link>.
      </p>
      {error && <div className="notice bad">{error}</div>}

      <div className="launch-layout">
        <div className="launch-main">
          <section className="launch-section">
            <div className="section-head">
              <h2>Tasks</h2>
              <button type="button" className="text-btn" onClick={() => setTaskIds(tasks.map((task) => task.id))}>Select all</button>
            </div>
            <TaskDropdown tasks={tasks} selected={taskIds} onChange={setTaskIds} />
          </section>

          <section className="launch-section">
            <div className="section-head">
              <h2>Languages</h2>
              <button type="button" className="text-btn" onClick={() => setLanguages(LANGUAGES.map((language) => language.id))}>Select all</button>
            </div>
            <div className="choice-row">
              {LANGUAGES.map((language) => {
                const selected = languages.includes(language.id);
                return (
                  <button
                    type="button"
                    key={language.id}
                    className={`choice choice-lang lang-${language.id} ${selected ? "selected" : ""}`}
                    onClick={() => setLanguages(toggle(languages, language.id))}
                  >
                    <span className="choice-check">{selected ? "✓" : ""}</span>
                    {language.label}
                  </button>
                );
              })}
            </div>
          </section>

          <section className="launch-section">
            <div className="section-head">
              <h2>Agents</h2>
              <button type="button" className="text-btn" onClick={selectReadyAgents}>Select ready</button>
            </div>
            <div className="choice-row agents-row">
              {agents.length === 0 ? <p className="lede" style={{ margin: 0 }}>Looking up installed CLIs…</p> : null}
              {agents.map((agent) => {
                const selected = agentIds.includes(agent.agent);
                return (
                  <button
                    type="button"
                    key={agent.agent}
                    className={`choice choice-agent agent-${agent.agent} ${selected ? "selected" : ""}`}
                    onClick={() => setAgentIds(toggle(agentIds, agent.agent))}
                  >
                    <span className="choice-check">{selected ? "✓" : ""}</span>
                    <span>
                      <strong>{shortAgent(agent.displayName)}</strong>
                      <small className={`badge ${readinessBadge(agent.readiness)}`}>{readinessLabel(agent.readiness)}</small>
                    </span>
                  </button>
                );
              })}
            </div>
            {agents.filter((agent) => agentIds.includes(agent.agent) && agent.readiness !== "installed_authenticated").map((agent) => (
              <div className="notice" key={agent.agent} style={{ marginTop: 12 }}>
                <strong>
                  {agent.readiness === "installed_auth_required"
                    ? `${agent.displayName} needs authentication.`
                    : `${agent.displayName} is not validated yet.`}
                </strong>{" "}
                Open <Link to="/agents">Agents</Link> and click Live test, or launch a run — a successful run also validates it.
              </div>
            ))}
          </section>

          <section className="launch-section">
            <div className="section-head">
              <h2>How many</h2>
            </div>
            <div className="count-row">
              <label className="count-field featured">
                Runs per combination
                <input
                  className="plain-number"
                  inputMode="numeric"
                  autoComplete="off"
                  value={repeatsText}
                  onChange={(e) => setRepeatsText(digits(e.target.value))}
                  onBlur={() => setRepeatsText(String(repetitions))}
                />
              </label>
              <label className="count-field">
                In parallel
                <input
                  className="plain-number"
                  inputMode="numeric"
                  autoComplete="off"
                  value={concurrencyText}
                  onChange={(e) => setConcurrencyText(digits(e.target.value))}
                  onBlur={() => setConcurrencyText(String(concurrency))}
                />
              </label>
            </div>
            <div className="count-row" style={{ marginTop: 12 }}>
              <label className="count-field">
                Minutes per run
                <input
                  className="plain-number"
                  inputMode="numeric"
                  autoComplete="off"
                  value={minutesText}
                  onChange={(e) => setMinutesText(digits(e.target.value))}
                  onBlur={() => setMinutesText(String(timeoutMinutes))}
                />
              </label>
              <label className="count-field">
                Minutes for whole batch
                <input
                  className="plain-number"
                  inputMode="numeric"
                  autoComplete="off"
                  value={batchMinutesText}
                  placeholder="No limit"
                  onChange={(e) => setBatchMinutesText(digits(e.target.value))}
                />
              </label>
            </div>
            <p className="hint">A run that hits its own budget is reported as timed out. Runs that never start because the batch budget expired are left out of later comparisons.</p>
          </section>

          <section className="launch-section">
            <label className={`choice ${measureApp ? "selected" : ""}`}>
              <input type="checkbox" checked={measureApp} onChange={(e) => setMeasureApp(e.target.checked)} />
              <span>
                <strong>Benchmark generated application</strong>
              </span>
            </label>
            {measureApp ? (
              <div className="perf-panel">
                <p className="hint" style={{ margin: 0 }}>
                  Optional first pass after hidden tests. You can rerun or change settings later on the Performance tab without regenerating code.
                  Agent optimized is a second generation pass — it cannot be added after the fact. Cross-language scores come from a shared external harness (wall time and peak RSS).
                </p>
                <div className="section-head">
                  <h2>Tracks</h2>
                </div>
                <div className="choice-stack tracks">
                  {TRACKS.map((track) => {
                    const on = perfTracks.includes(track.id);
                    return (
                      <button
                        type="button"
                        key={track.id}
                        className={`choice choice-track ${on ? "selected" : ""}`}
                        onClick={() => setPerfTracks(toggleTrack(perfTracks, track.id))}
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
                    <input
                      className="plain-number"
                      inputMode="numeric"
                      value={warmupText}
                      placeholder={String(selectedPerfDefaults.warmup)}
                      onChange={(e) => setWarmupText(digits(e.target.value))}
                    />
                  </label>
                  <label className="count-field">
                    Measured iterations
                    <input
                      className="plain-number"
                      inputMode="numeric"
                      value={measuredText}
                      placeholder={String(selectedPerfDefaults.measured)}
                      onChange={(e) => setMeasuredText(digits(e.target.value))}
                    />
                  </label>
                </div>
                <div className="count-row">
                  <label className="count-field">
                    Independent process forks
                    <input
                      className="plain-number"
                      inputMode="numeric"
                      value={forksText}
                      onChange={(e) => setForksText(digits(e.target.value))}
                      onBlur={() => setForksText(String(performanceForks))}
                    />
                  </label>
                  <label className="count-field">
                    Workload size (records)
                    <select value={String(workloadSize)} onChange={(e) => setWorkloadSize(Number(e.target.value))}>
                      <option value="10000">10 thousand</option>
                      <option value="100000">100 thousand</option>
                      <option value="1000000">1 million</option>
                      <option value="5000000">5 million</option>
                    </select>
                  </label>
                </div>
                {perfTracks.includes("agent_optimized") ? (
                  <label className="count-field">
                    Agent optimize budget (minutes)
                    <input
                      className="plain-number"
                      inputMode="numeric"
                      value={optimizeBudgetText}
                      onChange={(e) => setOptimizeBudgetText(digits(e.target.value))}
                      onBlur={() => setOptimizeBudgetText(String(optimizeBudgetMinutes))}
                    />
                  </label>
                ) : null}
              </div>
            ) : null}
          </section>

          <section className="launch-section">
            <div className="section-head">
              <h2>Model snapshot</h2>
            </div>
            <label>
              Models (optional, comma-separated)
              <input value={models} onChange={(e) => setModels(e.target.value)} placeholder="e.g. claude-sonnet-4-5, gpt-5.1-codex" />
            </label>
          </section>
        </div>

        <aside className="launch-rail">
          <div className="card launch-summary">
            <div className="metric">{planned}<small>runs in this batch</small></div>
            <p className="formula">
              {qty(taskIds.length, "task")}
              {" × "}{qty(languages.length, "language")}
              {" × "}{qty(agentIds.length, "agent")}
              {" × "}{qty(repetitions, "repeat")}
              {modelList.length > 0 ? ` × ${qty(modelList.length, "model")}` : ""}
              {agentPasses > 1 ? ` × ${qty(agentPasses, "agent pass")}` : ""}
            </p>
            <label>
              Batch name
              <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Optional · defaults to Batch N" />
            </label>
            <label>
              Notes
              <textarea value={description} onChange={(e) => setDescription(e.target.value)} placeholder="Optional context for later" />
            </label>
            <button className="launch-cta" onClick={launch} disabled={!canLaunch}>
              {busy ? "Launching…" : `▶ Launch ${planned} run${planned === 1 ? "" : "s"}`}
            </button>
            {!canLaunch && !busy && (
              <p className="hint">Pick at least one task, one language, and one agent.</p>
            )}
            <button
              className="secondary"
              onClick={() => postJson("/api/experiments/stop", {}).catch((e) => setError(e instanceof Error ? e.message : String(e)))}
            >
              Stop running batches
            </button>
          </div>
        </aside>
      </div>
    </div>
  );
}

function TaskDropdown({
  tasks,
  selected,
  onChange
}: {
  tasks: TaskSummary[];
  selected: string[];
  onChange: (ids: string[]) => void;
}) {
  const root = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState(false);
  const summary = selected.length === 0
    ? "Choose tasks"
    : selected.length === tasks.length && tasks.length > 0
      ? `All ${tasks.length} tasks`
      : selected.length === 1
        ? (tasks.find((task) => task.id === selected[0])?.title ?? "1 task")
        : `${selected.length} tasks`;

  useEffect(() => {
    if (!open) return;
    function onPointer(event: PointerEvent) {
      if (!root.current?.contains(event.target as Node)) {
        setOpen(false);
      }
    }
    function onKey(event: KeyboardEvent) {
      if (event.key === "Escape") setOpen(false);
    }
    document.addEventListener("pointerdown", onPointer);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("pointerdown", onPointer);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);

  const picked = tasks.filter((task) => selected.includes(task.id));

  return (
    <div ref={root} className={`filter-menu task-picker${open ? " open" : ""}`}>
      <button type="button" className="filter-menu-toggle task-picker-toggle" aria-expanded={open} onClick={() => setOpen((current) => !current)}>
        {summary}
      </button>
      {open ? (
        <div className="filter-menu-body task-picker-body">
          {tasks.map((task) => {
            const checked = selected.includes(task.id);
            return (
              <label key={task.id} className="inline">
                <input
                  type="checkbox"
                  checked={checked}
                  onChange={() => onChange(toggle(selected, task.id))}
                />
                <span>
                  <strong>{task.title}</strong>
                  <small>{task.categoryLabel} · {task.languages.join(" · ")}</small>
                </span>
              </label>
            );
          })}
        </div>
      ) : null}
      {picked.length > 0 ? (
        <div className="task-chips">
          {picked.map((task) => (
            <button type="button" key={task.id} className="task-chip" onClick={() => onChange(toggle(selected, task.id))}>
              {task.title} ×
            </button>
          ))}
        </div>
      ) : null}
    </div>
  );
}

function toggle(list: string[], id: string): string[] {
  return list.includes(id) ? list.filter((item) => item !== id) : [...list, id];
}

function digits(value: string): string {
  return value.replace(/[^\d]/g, "");
}

function qty(n: number, word: string): string {
  return `${n} ${n === 1 ? word : `${word}s`}`;
}

function parseCount(value: string, fallback: number): number {
  const n = parseInt(value, 10);
  return Number.isFinite(n) && n >= 1 ? n : fallback;
}

function parseOptionalCount(value: string): number | null {
  if (!value.trim()) {
    return null;
  }
  const n = parseInt(value, 10);
  return Number.isFinite(n) && n >= 0 ? n : null;
}

const TRACKS = [
  { id: "out_of_the_box", label: "Out of the box", question: "Default runtime and ordinary toolchain — what a customer gets today." },
  { id: "optimized_runtime", label: "Optimized runtime", question: "Documented language-specific optimizations — Leyden/CDS, PyPy, V8 compile cache — on the same program." },
  { id: "agent_optimized", label: "Agent optimized", question: "A second agent pass with a fixed optimize budget, measured on the default runtime." }
];

function toggleTrack(list: string[], id: string): string[] {
  const next = list.includes(id) ? list.filter((item) => item !== id) : [...list, id];
  return next.length === 0 ? ["out_of_the_box"] : next;
}

function shortAgent(name: string): string {
  return name.replace(/ CLI$/, "");
}

function readinessLabel(readiness: string): string {
  switch (readiness) {
    case "installed_authenticated": return "Validated";
    case "installed": return "Not validated";
    case "installed_auth_required": return "Sign in";
    case "not_installed": return "Missing";
    default: return "Broken";
  }
}

function readinessBadge(readiness: string): string {
  if (readiness === "installed_authenticated") return "ok";
  if (readiness === "not_installed") return "bad";
  return "warn";
}
