import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { getJson, postJson, type AgentStatus, type TaskSummary } from "../api";

const LANGUAGES = [
  { id: "java", label: "Java" },
  { id: "python", label: "Python" },
  { id: "typescript", label: "TypeScript" }
];

const WITHOUT = "without";

type CatalogSkill = {
  id: string;
  name: string;
  description?: string;
  filename: string;
};

type SkillLanguage = {
  id: string;
  label: string;
  folder: string;
  skills: CatalogSkill[];
};

export default function SetupPage() {
  const navigate = useNavigate();
  const [tasks, setTasks] = useState<TaskSummary[]>([]);
  const [agents, setAgents] = useState<AgentStatus[]>([]);
  const [taskIds, setTaskIds] = useState<string[]>([]);
  const [languages, setLanguages] = useState<string[]>(["java"]);
  const [languageSkills, setLanguageSkills] = useState<Record<string, string[]>>({ java: [WITHOUT] });
  const [skillCatalog, setSkillCatalog] = useState<SkillLanguage[]>([]);
  const [agentIds, setAgentIds] = useState<string[]>([]);
  const [models, setModels] = useState("");
  const [repeatsText, setRepeatsText] = useState("1");
  const [concurrencyText, setConcurrencyText] = useState("1");
  const [minutesText, setMinutesText] = useState("20");
  const [batchMinutesText, setBatchMinutesText] = useState("");
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    getJson<TaskSummary[]>("/api/tasks").then(setTasks).catch((e) => setError(e instanceof Error ? e.message : String(e)));
    getJson<AgentStatus[]>("/api/agents/status").then(setAgents).catch((e) => setError(e instanceof Error ? e.message : String(e)));
    getJson<{ languages: SkillLanguage[] }>("/api/skills")
      .then((body) => setSkillCatalog(body.languages || []))
      .catch((e) => setError(e instanceof Error ? e.message : String(e)));
  }, []);

  const repetitions = parseCount(repeatsText, 1);
  const concurrency = parseCount(concurrencyText, 1);
  const timeoutMinutes = parseCount(minutesText, 20);
  const batchTimeoutMinutes = parseOptionalCount(batchMinutesText);
  const modelList = models.split(",").map((s) => s.trim()).filter(Boolean);

  const planned = useMemo(() => {
    const selectedTasks = tasks.filter((task) => taskIds.includes(task.id));
    const modelCount = Math.max(1, modelList.length);
    let total = 0;
    for (const task of selectedTasks) {
      const langs = languages.filter((language) => task.languages.includes(language));
      for (const language of langs) {
        const skillCount = Math.max(0, (languageSkills[language] || []).length);
        total += skillCount * agentIds.length * modelCount * repetitions;
      }
    }
    return total;
  }, [tasks, taskIds, languages, languageSkills, agentIds, modelList.length, repetitions]);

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
    languageSkills: Object.fromEntries(languages.map((language) => [language, languageSkills[language] || [WITHOUT]]))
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

  function selectAllLanguages() {
    const ids = LANGUAGES.map((language) => language.id);
    setLanguages(ids);
    setLanguageSkills((current) => {
      const next = { ...current };
      for (const id of ids) {
        if (!next[id] || next[id].length === 0) next[id] = [WITHOUT];
      }
      return next;
    });
  }

  function toggleLanguage(id: string) {
    setLanguages((current) => {
      const next = toggle(current, id);
      setLanguageSkills((skills) => {
        if (next.includes(id)) {
          return { ...skills, [id]: skills[id]?.length ? skills[id] : [WITHOUT] };
        }
        const copy = { ...skills };
        delete copy[id];
        return copy;
      });
      return next;
    });
  }

  function toggleSkill(language: string, skillId: string) {
    setLanguageSkills((current) => {
      const selected = current[language] || [WITHOUT];
      return { ...current, [language]: toggle(selected, skillId) };
    });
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
              <button type="button" className="text-btn" onClick={selectAllLanguages}>Select all</button>
            </div>
            <div className="choice-row">
              {LANGUAGES.map((language) => {
                const selected = languages.includes(language.id);
                return (
                  <button
                    type="button"
                    key={language.id}
                    className={`choice choice-lang lang-${language.id} ${selected ? "selected" : ""}`}
                    onClick={() => toggleLanguage(language.id)}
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
              <h2>Skills</h2>
            </div>
            <p className="hint" style={{ marginTop: 0 }}>
              Each selected skill is a separate run for that language, including <strong>Without a skill</strong>.
              Drop files in <code>skills/java/&lt;skill-id&gt;.md</code> (same for python and typescript).
            </p>
            {languages.length === 0 ? (
              <p className="lede" style={{ margin: 0 }}>Select a language first.</p>
            ) : languages.map((languageId) => {
              const meta = skillCatalog.find((item) => item.id === languageId) || LANGUAGES.find((item) => item.id === languageId);
              const label = meta && "label" in meta ? meta.label : languageId;
              const available = skillCatalog.find((item) => item.id === languageId)?.skills ?? [];
              const selected = languageSkills[languageId] || [WITHOUT];
              return (
                <div key={languageId} className={`skill-lang lang-${languageId}`}>
                  <h3>{label}</h3>
                  <div className="choice-row">
                    <button
                      type="button"
                      className={`choice choice-skill ${selected.includes(WITHOUT) ? "selected" : ""}`}
                      onClick={() => toggleSkill(languageId, WITHOUT)}
                    >
                      <span className="choice-check">{selected.includes(WITHOUT) ? "✓" : ""}</span>
                      Without a skill
                    </button>
                    {available.map((skill) => {
                      const on = selected.includes(skill.id);
                      return (
                        <button
                          type="button"
                          key={skill.id}
                          className={`choice choice-skill ${on ? "selected" : ""}`}
                          onClick={() => toggleSkill(languageId, skill.id)}
                          title={skill.description || skill.filename}
                        >
                          <span className="choice-check">{on ? "✓" : ""}</span>
                          <span>
                            <strong>{skill.name}</strong>
                            <small>{skill.filename}</small>
                          </span>
                        </button>
                      );
                    })}
                  </div>
                  {available.length === 0 ? (
                    <p className="hint">No skill files yet. Add <code>skills/{languageId}/your-skill.md</code>.</p>
                  ) : null}
                </div>
              );
            })}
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
              {" × "}{qty(agentIds.length, "agent")}
              {" × "}{qty(variantCount(languages, languageSkills), "language variant")}
              {" × "}{qty(repetitions, "repeat")}
              {modelList.length > 0 ? ` × ${qty(modelList.length, "model")}` : ""}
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

function variantCount(languages: string[], languageSkills: Record<string, string[]>): number {
  return languages.reduce((sum, language) => sum + Math.max(0, (languageSkills[language] || []).length), 0);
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
