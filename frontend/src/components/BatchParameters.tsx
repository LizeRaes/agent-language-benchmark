import { useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import type { AgentStatus } from "../api";
import ParameterValue, { parameterTone } from "./ParameterValue";
import { useBatchCatalog, type Option, type Parameter } from "./useBatchCatalog";

export type { Option } from "./useBatchCatalog";

export type Matrix = {
  taskIds: string[];
  languages: string[];
  agents: string[];
  toolingProfiles: string[];
  languageSkills: Record<string, string[]>;
  languageMcp?: Record<string, string[]>;
  factorialSkills?: boolean;
  factorialMcp?: boolean;
  agentModels: Record<string, string[]>;
  repetitions: number;
  concurrency: number;
  timeout: string;
  batchTimeout?: string;
};

export const defaultMatrix: Matrix = {
  taskIds: [], languages: ["java"], agents: [], toolingProfiles: ["baseline"],
  languageSkills: {}, agentModels: {}, repetitions: 1, concurrency: 1, timeout: "PT2M"
};

export function matrixReady(matrix: Matrix) {
  return matrix.taskIds.length > 0 && matrix.languages.length > 0 && matrix.agents.length > 0 && matrix.toolingProfiles.length > 0;
}

export function BatchParameters({ value, change, target = false }: {
  value: Matrix;
  change: (matrix: Matrix) => void;
  target?: boolean;
}) {
  const { tasks, agents, languages, profiles, parameters, skills, error } = useBatchCatalog();

  const set = <K extends keyof Matrix>(key: K, next: Matrix[K]) => change({ ...value, [key]: next });
  const taskOptions = tasks.map((task) => ({ id: task.id, label: task.title, detail: task.family + " · " + task.version }));
  const compatible = new Set(tasks.filter((task) => value.taskIds.includes(task.id)).flatMap((task) => task.languages));
  const languageOptions = languages.filter((item) => !value.taskIds.length || compatible.has(item.id) || value.languages.includes(item.id))
    .map((item) => ({ ...item, detail: value.taskIds.length && !compatible.has(item.id) ? "No selected task supports this language" : undefined }));
  const agentOptions = agents.map((agent) => ({ id: agent.agent, label: agent.displayName, detail: agent.readiness.replaceAll("_", " ") }));

  return (
    <div className="parameter-form">
      {error && <div role="alert" className="notice bad">{error}</div>}
      <section className="parameter-section">
        <h2>Workload</h2>
        <div className="parameter-grid">
          <MultiSelect label="Task" options={taskOptions} selected={value.taskIds} onChange={(ids) => set("taskIds", ids)} />
          <MultiSelect label="Language" options={languageOptions} selected={value.languages} onChange={(ids) => set("languages", ids)} />
        </div>
      </section>
      <section className="parameter-section">
        <h2>Coding agent</h2>
        <div className="parameter-grid">
          <MultiSelect label="Agent" options={agentOptions} selected={value.agents} onChange={(ids) => set("agents", ids)} />
          {agents.filter((agent) => value.agents.includes(agent.agent)).map((agent) => (
            <ModelControl key={agent.agent} agent={agent}
              selected={value.agentModels[agent.agent] ?? [""]}
              onChange={(ids) => set("agentModels", { ...value.agentModels, [agent.agent]: ids })} />
          ))}
        </div>
        <p className="parameter-links"><Link to="/agents">Agent settings and authentication</Link></p>
      </section>
      <section className="parameter-section">
        <h2>Skills, tools and instructions</h2>
        <div className="parameter-grid">
          {value.languages.map((language) => {
            const group = skills.find((item) => item.id === language);
            return <MultiSelect key={language} label={value.languages.length === 1 ? "Skills" : (group?.label || language) + " skills"}
              options={[{ id: "without", label: "Without a skill" }, ...(group?.skills || []).map((skill) => ({
                id: skill.id, label: skill.name, detail: skill.description
              }))]} selected={value.languageSkills[language] ?? ["without"]}
              onChange={(ids) => set("languageSkills", { ...value.languageSkills, [language]: ids })} />;
          })}
          <PlannedFields parameters={parameters.filter((param) => param.category === "Skills, tools and instructions" && !param.supported)} />
          <MultiSelect label="Tooling profile" options={profiles} selected={value.toolingProfiles} onChange={(ids) => set("toolingProfiles", ids)} />
        </div>
      </section>
      <section className="parameter-section">
        <h2>Platform</h2>
        <div className="parameter-grid">
          <PlannedFields parameters={parameters.filter((param) => param.category === "Platform" && !param.supported)} />
        </div>
      </section>
      <section className="parameter-section">
        <h2>{target ? "Coverage and follow-up batches" : "Execution controls"}</h2>
        <div className="parameter-grid">
          <NumberField label={target ? "Target finished runs per combination" : "Repetitions per combination"}
            value={value.repetitions} change={(count) => set("repetitions", count)} />
          <NumberField label="Parallel runs" value={value.concurrency} change={(count) => set("concurrency", count)} />
          <NumberField label="Max minutes per run" value={minutes(value.timeout, 2)} change={(count) => set("timeout", "PT" + count + "M")} />
          <label>Minutes for the whole batch
            <input type="number" min={1} value={value.batchTimeout ? minutes(value.batchTimeout, 1) : ""}
              placeholder="No limit" onChange={(event) => set("batchTimeout", event.target.value ? "PT" + event.target.value + "M" : undefined)} />
          </label>
        </div>
      </section>
    </div>
  );
}

export function ModelControl({ agent, selected, onChange }: { agent: AgentStatus; selected: string[]; onChange: (ids: string[]) => void }) {
  const [custom, setCustom] = useState("");
  const distinct = [...new Set([...(agent.suggestedModels || []), ...selected.filter(Boolean)])];
  return <div>
    <MultiSelect label={agent.displayName + " model"} selected={selected}
      options={[{ id: "", label: "Agent default" }, ...distinct.map((id) => ({ id, label: id }))]} onChange={onChange} />
    <details className="parameter-custom">
      <summary>Enter a custom model</summary>
      <div className="choice-row">
        <input aria-label={"Custom model for " + agent.displayName} value={custom} onChange={(event) => setCustom(event.target.value)} />
        <button type="button" className="secondary" disabled={!custom.trim()} onClick={() => {
          onChange([...new Set([...selected, custom.trim()])]);
          setCustom("");
        }}>Add model</button>
      </div>
    </details>
  </div>;
}

export function MultiSelect({ label, options, selected, onChange }: {
  label: string; options: Option[]; selected: string[]; onChange: (ids: string[]) => void;
}) {
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  useEffect(() => {
    if (!open) return;
    function outside(event: PointerEvent) {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    }
    function escape(event: KeyboardEvent) {
      if (event.key === "Escape" && root.current?.contains(document.activeElement)) {
        setOpen(false);
        trigger.current?.focus();
      }
    }
    document.addEventListener("pointerdown", outside);
    document.addEventListener("keydown", escape);
    return () => {
      document.removeEventListener("pointerdown", outside);
      document.removeEventListener("keydown", escape);
    };
  }, [open]);
  const picked = selected.map((id) => ({ id, label: options.find((option) => option.id === id)?.label ?? id })).filter((item) => item.label);
  return (
    <div ref={root} className={"parameter-select filter-menu task-picker" + (open ? " open" : "")}>
      <span className="parameter-label">{label}</span>
      <button ref={trigger} type="button" className="filter-menu-toggle task-picker-toggle" aria-expanded={open}
        aria-label={label + ": " + (picked.map((item) => item.label).join(", ") || "Choose")} onClick={() => setOpen(!open)}>
        {picked.length ? picked.map((item) => <ParameterValue key={item.id} label={item.label} value={item.id} />) : "Choose"}
      </button>
      {open && <div className="filter-menu-body task-picker-body">
        {options.length === 0 && <p className="hint">No available choices</p>}
        {options.map((option) => <label key={option.id} className="inline parameter-option"
          data-parameter-tone={selected.includes(option.id) ? parameterTone(option.id || option.label) : undefined}>
          <input type="checkbox" checked={selected.includes(option.id)} onChange={() => onChange(
            selected.includes(option.id) ? selected.filter((item) => item !== option.id) : [...selected, option.id]
          )} />
          <span><strong>{option.label}</strong>{option.detail && <small>{option.detail}</small>}</span>
        </label>)}
      </div>}
    </div>
  );
}

const plannedDefaults: Record<string, string> = {
  mcp: "Without MCP", tools: "Default", instructions: "Default", runtime: "Installed runtime",
  languageFeatures: "Default", buildTool: "Task default", dependencies: "Task default", executionEnvironment: "Local"
};

function PlannedFields({ parameters }: { parameters: Parameter[] }) {
  return <>{parameters.map((parameter) => (
    <label key={parameter.id} className="planned-parameter">
      <span>{parameter.label} <small>Coming soon</small></span>
      <select disabled title={parameter.description}><option>{plannedDefaults[parameter.id] || "Default"}</option></select>
    </label>
  ))}</>;
}

export function NumberField({ label, value, change }: { label: string; value: number; change: (value: number) => void }) {
  const [draft, setDraft] = useState<string | null>(null);
  return <label>{label}<input type="number" min={1} step={1} value={draft ?? value}
    onChange={(event) => {
      const text = event.target.value;
      setDraft(text);
      const next = Number(text);
      if (Number.isSafeInteger(next) && next >= 1) change(next);
    }}
    onBlur={() => setDraft(null)} /></label>;
}

function minutes(duration: string, fallback: number) {
  const match = /^(?:PT)(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$/.exec(duration);
  return match ? Number(match[1] || 0) * 60 + Number(match[2] || 0) + Math.ceil(Number(match[3] || 0) / 60) || fallback : fallback;
}
