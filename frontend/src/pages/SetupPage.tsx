import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { getJson, postJson, runLabel, statusLabel, type AgentStatus, type RunRow, type TaskSummary } from "../api";
import ExperimentContext, { type ContextSummary } from "../components/ExperimentContext";

type Option = { id: string; label: string; detail?: string };
type SkillLanguage = { id: string; label: string; skills: { id: string; name: string; description?: string }[] };
type Parameter = { id: string; label: string; category: string; description: string; supported: boolean };
type Preview = {
  plannedAttempts: number;
  validCombinations: number;
  excludedOptions: number;
  exclusions: Record<string, number>;
  reusedRuns: number;
  repetitions: number;
  context: ContextSummary;
};
type Metadata = { languages: { id: string; name: string }[]; toolingProfiles: { id: string; description: string }[] };

const WITHOUT = "without";
const ACTIVE = new Set(["queued", "preparing", "agent_running", "evaluating", "paused", "running"]);

export default function SetupPage() {
  const navigate = useNavigate();
  const [tasks, setTasks] = useState<TaskSummary[]>([]);
  const [agents, setAgents] = useState<AgentStatus[]>([]);
  const [metadata, setMetadata] = useState<Metadata>({ languages: [], toolingProfiles: [] });
  const [parameters, setParameters] = useState<Parameter[]>([]);
  const [skills, setSkills] = useState<SkillLanguage[]>([]);
  const [historicalRuns, setHistoricalRuns] = useState<RunRow[]>([]);
  const [taskIds, setTaskIds] = useState<string[]>([]);
  const [languages, setLanguages] = useState(["java"]);
  const [agentIds, setAgentIds] = useState<string[]>([]);
  const [toolingProfiles, setToolingProfiles] = useState(["baseline"]);
  const [languageSkills, setLanguageSkills] = useState<Record<string, string[]>>({});
  const [agentModels, setAgentModels] = useState<Record<string, string[]>>({});
  const [customModels, setCustomModels] = useState<Record<string, string>>({});
  const [reusedRunIds, setReusedRunIds] = useState<string[]>([]);
  const [reuseOnly, setReuseOnly] = useState(false);
  const [repetitions, setRepetitions] = useState(1);
  const [concurrency, setConcurrency] = useState(1);
  const [timeout, setTimeoutMinutes] = useState(20);
  const [batchTimeout, setBatchTimeout] = useState("");
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [researchQuestion, setResearchQuestion] = useState("");
  const [hypothesis, setHypothesis] = useState("");
  const [search, setSearch] = useState("");
  const [preview, setPreview] = useState<{ request: string; result: Preview } | null>(null);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const report = (failure: unknown) => setError(String(failure));
    getJson<TaskSummary[]>("/api/tasks").then(setTasks).catch(report);
    getJson<AgentStatus[]>("/api/agents/status").then(setAgents).catch(report);
    getJson<Metadata>("/api/meta").then(setMetadata).catch(report);
    getJson<Parameter[]>("/api/experiments/parameters").then(setParameters).catch(report);
    getJson<{ languages: SkillLanguage[] }>("/api/skills").then((value) => setSkills(value.languages)).catch(report);
    getJson<RunRow[]>("/api/runs").then((runs) => setHistoricalRuns(runs.filter((run) => !ACTIVE.has(run.status)))).catch(report);
  }, []);

  const canPreview = reuseOnly ? reusedRunIds.length > 0 :
    taskIds.length > 0 && languages.length > 0 && agentIds.length > 0 && toolingProfiles.length > 0;
  const request = useMemo(() => JSON.stringify({
    parameterSelections: reuseOnly ? {} : { taskId: taskIds, language: languages, agent: agentIds, toolingProfile: toolingProfiles },
    languageSkills: Object.fromEntries(languages.map((language) => [language, languageSkills[language] ?? [WITHOUT]])),
    agentModels: Object.fromEntries(agentIds.map((agent) => [agent, agentModels[agent] ?? [""]])),
    reusedRunIds, reuseOnly, repetitions, concurrency,
    timeout: "PT" + timeout + "M",
    batchTimeout: batchTimeout ? "PT" + batchTimeout + "M" : undefined,
    name: name.trim() || undefined,
    description: description.trim() || undefined,
    researchQuestion: researchQuestion.trim() || undefined,
    hypothesis: hypothesis.trim() || undefined
  }), [agentIds, agentModels, batchTimeout, concurrency, description, hypothesis, languageSkills, languages, name,
    repetitions, researchQuestion, reusedRunIds, reuseOnly, taskIds, timeout, toolingProfiles]);

  useEffect(() => {
    setPreviewError(null);
    if (!canPreview) return;
    let active = true;
    const timer = window.setTimeout(() => {
      postJson<Preview>("/api/experiments/plan", JSON.parse(request)).then((result) => {
        if (active) setPreview({ request, result });
      }).catch((failure) => {
        if (active) setPreviewError(String(failure));
      });
    }, 180);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [canPreview, request]);

  const result = canPreview && preview?.request === request ? preview.result : null;
  const canLaunch = !busy && result != null && (result.plannedAttempts > 0 || (reuseOnly && result.reusedRuns > 0));
  const taskOptions = tasks.map((task) => ({ id: task.id, label: task.title, detail: task.family + " · " + task.version }));
  const compatibleLanguages = new Set(tasks.filter((task) => taskIds.includes(task.id)).flatMap((task) => task.languages));
  const languageOptions = metadata.languages
    .filter((language) => !taskIds.length || compatibleLanguages.has(language.id) || languages.includes(language.id))
    .map((language) => ({ id: language.id, label: language.name, detail: compatibleLanguages.has(language.id) || !taskIds.length ? undefined : "No selected task supports this language" }));
  const agentOptions = agents.map((agent) => ({ id: agent.agent, label: agent.displayName, detail: agent.readiness.replaceAll("_", " ") }));
  const historyOptions = historicalRuns.filter((run) => reusedRunIds.includes(run.id)
    || [runLabel(run), run.task_id, run.language, run.agent, run.experiment_name, run.model].join(" ").toLowerCase().includes(search.toLowerCase()))
    .map((run) => ({ id: run.id, label: runLabel(run) + " · " + (run.taskTitle || run.task_id),
      detail: [run.language, run.agent, run.modelSnapshot || run.model, statusLabel(run.status)].filter(Boolean).join(" · ") }));
  const label = (id: string, fallback: string) => parameters.find((parameter) => parameter.id === id)?.label || fallback;
  const planned = (category: string) => parameters.filter((parameter) => parameter.category === category && !parameter.supported);

  async function launch() {
    if (!canLaunch) return;
    setBusy(true);
    setError(null);
    try {
      const started = await postJson<{ experimentId: string }>("/api/experiments/run", JSON.parse(request));
      navigate(reuseOnly ? "/batches?batchId=" + started.experimentId : "/live?batchId=" + started.experimentId);
    } catch (failure) {
      setError(String(failure));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="launch">
      <h1>Configure an experiment</h1>
      {error && <div className="notice bad">{error}</div>}
      <div className="launch-layout">
        <div className="launch-main">
          <section className="launch-section">
            <h2>Run selection</h2>
            <label className="inline">
              <input type="checkbox" checked={reuseOnly} onChange={(event) => setReuseOnly(event.target.checked)} />
              Use only finished runs
            </label>
            <label>Find historical runs
              <input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Search by batch, task, language or agent" />
            </label>
            <MultiSelect label="Historical runs" options={historyOptions} selected={reusedRunIds} onChange={setReusedRunIds} />
          </section>
          {!reuseOnly && <>
            <section className="launch-section">
              <h2>Workload</h2>
              <MultiSelect label={label("taskId", "Task")} options={taskOptions} selected={taskIds} onChange={setTaskIds} />
              <MultiSelect label={label("language", "Language")} options={languageOptions} selected={languages} onChange={setLanguages} />
            </section>
            <section className="launch-section">
              <h2>Coding agent</h2>
              <MultiSelect label={label("agent", "Coding agent")} options={agentOptions} selected={agentIds} onChange={setAgentIds} />
              <button type="button" className="text-btn" onClick={() => setAgentIds(agents.filter((agent) => agent.readiness === "installed_authenticated").map((agent) => agent.agent))}>
                Select authenticated agents
              </button>
              {agents.filter((agent) => agentIds.includes(agent.agent)).map((agent) => {
                const selected = agentModels[agent.agent] ?? [""];
                const values = [...new Set([...(agent.suggestedModels || []), ...selected.filter(Boolean)])];
                return <div key={agent.agent}>
                  <MultiSelect label={agent.displayName + " models"} selected={selected}
                    options={[{ id: "", label: "Agent default" }, ...values.map((id) => ({ id, label: id }))]}
                    onChange={(ids) => setAgentModels((current) => ({ ...current, [agent.agent]: ids }))} />
                  <label>Custom model for {agent.displayName}
                    <input value={customModels[agent.agent] || ""} onChange={(event) => setCustomModels({ ...customModels, [agent.agent]: event.target.value })} />
                  </label>
                  <button type="button" className="text-btn" disabled={!customModels[agent.agent]?.trim()} onClick={() => {
                    const value = customModels[agent.agent].trim();
                    setAgentModels({ ...agentModels, [agent.agent]: [...new Set([...selected, value])] });
                    setCustomModels({ ...customModels, [agent.agent]: "" });
                  }}>Add model</button>
                </div>;
              })}
              <PlannedParameters parameters={planned("Coding agent")} />
              <Link to="/agents">Agent settings and authentication</Link>
            </section>
            <section className="launch-section">
              <h2>Skills, tools and instructions</h2>
              {languages.map((language) => {
                const group = skills.find((item) => item.id === language);
                return <MultiSelect key={language} label={(group?.label || language) + " skills"}
                  options={[{ id: WITHOUT, label: "Without a skill" }, ...(group?.skills || []).map((skill) => ({ id: skill.id, label: skill.name, detail: skill.description }))]}
                  selected={languageSkills[language] ?? [WITHOUT]}
                  onChange={(ids) => setLanguageSkills((current) => ({ ...current, [language]: ids }))} />;
              })}
              <MultiSelect label={label("toolingProfile", "Tooling profile")} options={metadata.toolingProfiles.map((profile) => ({ id: profile.id, label: profile.id, detail: profile.description }))}
                selected={toolingProfiles} onChange={setToolingProfiles} />
              <PlannedParameters parameters={planned("Skills, tools and instructions")} />
            </section>
            <section className="launch-section">
              <h2>Platform and environment</h2>
              <PlannedParameters parameters={planned("Platform")} />
            </section>
            <section className="launch-section">
              <h2>Execution controls</h2>
              <div className="count-row">
                <NumberField label="Runs per combination" value={repetitions} change={setRepetitions} />
                <NumberField label="Parallel runs" value={concurrency} change={setConcurrency} />
                <NumberField label="Minutes per run" value={timeout} change={setTimeoutMinutes} />
                <label>Minutes for the whole batch
                  <input type="number" min={1} value={batchTimeout} placeholder="No limit" onChange={(event) => setBatchTimeout(event.target.value)} />
                </label>
              </div>
            </section>
          </>}
          {result && <section className="launch-section">
            <h2>Experimental context</h2>
            <ExperimentContext context={result.context} />
            {result.excludedOptions > 0 && <details>
              <summary>{result.excludedOptions} excluded combinations</summary>
              <ul>{Object.entries(result.exclusions).map(([reason, count]) => <li key={reason}>{reason} ({count})</li>)}</ul>
            </details>}
          </section>}
        </div>
        <aside className="launch-rail">
          <div className="card launch-summary">
            <h2>Experiment preview</h2>
            {result ? <p className="formula">
              {result.validCombinations} combinations · {result.repetitions} repetitions<br />
              {result.plannedAttempts} new runs · {result.reusedRuns} reused runs
            </p> : <p className="hint">{canPreview ? "Waiting for planner preview…" : "Select inputs for new runs or choose finished runs."}</p>}
            {previewError && <p className="notice bad">{previewError}</p>}
            <label>Experiment title<input value={name} onChange={(event) => setName(event.target.value)} /></label>
            <label>Research question<textarea value={researchQuestion} onChange={(event) => setResearchQuestion(event.target.value)} /></label>
            <label>Hypothesis<textarea value={hypothesis} onChange={(event) => setHypothesis(event.target.value)} /></label>
            <label>Notes<textarea value={description} onChange={(event) => setDescription(event.target.value)} /></label>
            <button type="button" className="launch-cta" disabled={!canLaunch} onClick={launch}>
              {busy ? "Creating…" : reuseOnly ? "Create experiment" : "Launch experiment"}
            </button>
          </div>
        </aside>
      </div>
    </div>
  );
}

function MultiSelect({ label, options, selected, onChange }: {
  label: string;
  options: Option[];
  selected: string[];
  onChange: (selection: string[]) => void;
}) {
  const root = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState(false);
  const [trigger, setTrigger] = useState<HTMLButtonElement | null>(null);
  useEffect(() => {
    if (!open) return;
    function closeOutside(event: PointerEvent) {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    }
    function closeOnEscape(event: KeyboardEvent) {
      if (event.key === "Escape" && root.current?.contains(document.activeElement)) {
        setOpen(false);
        trigger?.focus();
      }
    }
    document.addEventListener("pointerdown", closeOutside);
    document.addEventListener("keydown", closeOnEscape);
    return () => {
      document.removeEventListener("pointerdown", closeOutside);
      document.removeEventListener("keydown", closeOnEscape);
    };
  }, [open, trigger]);

  const picked = options.filter((option) => selected.includes(option.id));
  const toggle = (id: string) => onChange(selected.includes(id) ? selected.filter((item) => item !== id) : [...selected, id]);
  return <div className="parameter-select">
    <div ref={root} className={"filter-menu task-picker" + (open ? " open" : "")}>
      <button ref={setTrigger} type="button" className="filter-menu-toggle task-picker-toggle" aria-expanded={open}
        onClick={() => setOpen(!open)}>{label} · {picked.length ? picked.length + " selected" : "Choose"}</button>
      {open && <div className="filter-menu-body task-picker-body">
        {options.length > 0 && <div className="choice-row">
          <button type="button" className="text-btn" onClick={() => onChange(options.map((option) => option.id))}>Select all shown</button>
          <button type="button" className="text-btn" onClick={() => onChange([])}>Clear</button>
        </div>}
        {options.length === 0 && <p className="hint">No available choices</p>}
        {options.map((option) => <label key={option.id} className="inline">
          <input type="checkbox" checked={selected.includes(option.id)} onChange={() => toggle(option.id)} />
          <span><strong>{option.label}</strong>{option.detail && <small>{option.detail}</small>}</span>
        </label>)}
      </div>}
    </div>
    {picked.length > 0 && <div className="task-chips">{picked.map((option) => (
      <button type="button" key={option.id} className="task-chip" onClick={() => toggle(option.id)}>
        {option.label} ×
      </button>
    ))}</div>}
  </div>;
}

function PlannedParameters({ parameters }: { parameters: Parameter[] }) {
  return <div className="choice-row">{parameters.map((parameter) => (
    <button type="button" key={parameter.id} className="secondary" disabled title={parameter.description}>
      {parameter.label} · Coming soon
    </button>
  ))}</div>;
}

function NumberField({ label, value, change }: { label: string; value: number; change: (value: number) => void }) {
  return <label>{label}<input type="number" min={1} value={value}
    onChange={(event) => change(Math.max(1, Number(event.target.value) || 1))} /></label>;
}
