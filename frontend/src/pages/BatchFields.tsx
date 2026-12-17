import { useEffect, useId, useRef, useState } from "react";
import { Link } from "react-router-dom";
import type { Matrix } from "../components/BatchParameters";
import { parameterTone } from "../components/ParameterValue";
import { useBatchCatalog, type Option } from "../components/useBatchCatalog";
import styles from "./SetupPage.module.css";
import { toolLabel } from "../components/tooling";
import { taskCategories } from "../taskCategories";
import { modernizationSkillSource, needsModernizationImport } from "../components/skillSources";

export type LaunchFields = {
  taskIds: string[];
  languages: string[];
  agents: string[];
  languageSkills: Record<string, string[]>;
  languageMcp?: Record<string, string[]>;
  factorialSkills?: boolean;
  factorialMcp?: boolean;
  agentModels: Record<string, string[]>;
  toolingProfiles: string[];
  repetitions: string;
  concurrency: string;
  timeout: string;
  batchTimeout: string;
};

export const initialLaunchFields: LaunchFields = {
  taskIds: [], languages: ["java"], agents: ["codex"], languageSkills: {}, languageMcp: {}, agentModels: {},
  toolingProfiles: ["baseline"], repetitions: "1", concurrency: "1", timeout: "2", batchTimeout: ""
};

export function launchFieldsFromMatrix(matrix: Matrix): LaunchFields {
  const minutes = (value: string) => {
    const match = /^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?$/.exec(value);
    return match ? String(Math.ceil(Number(match[1] || 0) * 60 + Number(match[2] || 0) + Number(match[3] || 0) / 60)) : "2";
  };
  return {
    ...matrix, languageSkills: matrix.languageSkills ?? {}, agentModels: matrix.agentModels ?? {},
    repetitions: String(matrix.repetitions), concurrency: String(matrix.concurrency),
    timeout: minutes(matrix.timeout), batchTimeout: matrix.batchTimeout ? minutes(matrix.batchTimeout) : ""
  };
}

export function launchMatrix(fields: LaunchFields) {
  const { taskIds, languages, agents, toolingProfiles, languageSkills, languageMcp = {}, agentModels, repetitions, concurrency, timeout, batchTimeout } = fields;
  const controlsValid = [repetitions, concurrency, timeout].every(positiveWholeNumber)
    && (batchTimeout === "" || positiveWholeNumber(batchTimeout));
  const optionsReady = taskIds.length > 0 && languages.length > 0 && agents.length > 0 && toolingProfiles.length > 0
    && (fields.factorialSkills || languages.every((language) => (languageSkills[language] ?? ["without"]).length > 0))
    && (fields.factorialMcp || languages.every((language) => (languageMcp[language] ?? [""]).length > 0))
    && agents.every((agent) => (agentModels[agent] ?? [""]).length > 0);
  const matrix: Matrix | null = controlsValid && optionsReady ? {
    taskIds, languages, agents, toolingProfiles,
    languageSkills: Object.fromEntries(languages.map((language) => [language, languageSkills[language] ?? ["without"]])),
    languageMcp: Object.fromEntries(languages.filter((language) => languageMcp[language]?.some(Boolean))
      .map((language) => [language, languageMcp[language]])),
    factorialSkills: fields.factorialSkills || undefined,
    factorialMcp: fields.factorialMcp || undefined,
    agentModels: Object.fromEntries(agents.map((agent) => [agent, agentModels[agent] ?? [""]])),
    repetitions: Number(repetitions), concurrency: Number(concurrency),
    timeout: "PT" + timeout + "M",
    batchTimeout: batchTimeout ? "PT" + batchTimeout + "M" : undefined
  } : null;
  return { controlsValid, optionsReady, matrix };
}

const defaultModel = { id: "", label: "Agent default" };
const withoutSkill = { id: "without", label: "Without a skill" };
const languageNames: Record<string, string> = { java: "Java", python: "Python", typescript: "TypeScript" };
const runtimes: Record<string, [string, string]> = {
  java: ["JDK version", "Installed JDK"],
  python: ["Python version", "Installed Python"],
  typescript: ["Node.js version", "Installed Node.js"]
};

export default function BatchFields({ value, update, catalog, disabled = false, comparison = false }: {
  value: LaunchFields; update: (change: (current: LaunchFields) => LaunchFields) => void;
  catalog: ReturnType<typeof useBatchCatalog>; disabled?: boolean; comparison?: boolean;
}) {
  const { taskIds, languages, agents, toolingProfiles, languageSkills, languageMcp = {}, agentModels, repetitions, concurrency, timeout, batchTimeout } = value;
  const set = <K extends keyof LaunchFields>(field: K, value: LaunchFields[K]) =>
    update((current) => ({ ...current, [field]: value }));
  const languageOptions = (catalog.loading ? Object.entries(languageNames).map(([id, label]) => ({ id, label })) :
    catalog.languages).map((language) => ({ ...language, label: languageNames[language.id] ?? language.label }));
  const agentOptions = catalog.loading ? [{ id: "codex", label: "Codex CLI" }] : catalog.agents.map((agent) => ({
    id: agent.agent, label: agent.displayName, detail: agent.readiness.replaceAll("_", " ")
  }));

  const taskOptions = catalog.tasks.map((task) => ({
    id: task.id, label: `${task.title} (v. ${task.version}${task.hasPerformance ? " · perf. harness present" : ""})`,
    detail: task.performanceLanguages?.length ? task.performanceLanguages.map((id) => languageNames[id] ?? id).join(", ") : undefined,
    group: taskCategories.some(({ id }) => id === task.category) ? task.category : "varia"
  }));
  const taskGroups = taskCategories.map((group) => ({
    ...group, options: taskOptions.filter((option) => option.group === group.id)
  })).filter((group) => group.options.length > 0);

  return <fieldset className={styles.batchFields} disabled={disabled}>
    <section className={styles.section}>
      <h2>Workload</h2>
      <Dropdown label="Tasks" options={taskOptions} groups={taskGroups}
        selected={taskIds} change={(value) => set("taskIds", value)} />
    </section>

    <section className={styles.section}>
      <h2>Languages</h2>
      <Dropdown label="Languages" options={languageOptions} selected={languages} change={(value) => set("languages", value)} />
      <div className={styles.configurations}>
        {languages.map((language) => {
          const label = languageOptions.find((item) => item.id === language)?.label ?? language;
          const group = catalog.skills.find((item) => item.id === language);
          const needsImport = needsModernizationImport(group);
          const tooling = catalog.tooling[language];
          const [runtimeLabel, runtimeValue] = runtimes[language] ?? ["Runtime version", "Installed runtime"];
          return (
            <fieldset key={language} className={styles.configuration} data-parameter-tone={parameterTone(language)}>
              <legend>{label}</legend>
              <div className={styles.languageFields}>
                <PlannedField label={runtimeLabel} value={runtimeValue} language={label} options={tooling?.jdkVersions} />
                <div className={styles.field}>
                  <Dropdown label="Skills" scope={label}
                    options={[withoutSkill, ...(group?.skills || []).map((skill) => ({
                      id: skill.id, label: skill.name + (skill.skillCommit ? " · " + skill.skillCommit.slice(0, 10) : ""),
                      detail: skill.description
                    })), ...(needsImport ? [{
                      id: modernizationSkillSource.id, label: modernizationSkillSource.name,
                      detail: "Import required", disabled: true
                    }] : [])]}
                    selected={languageSkills[language] ?? [withoutSkill.id]}
                    change={(values) => set("languageSkills", { ...languageSkills, [language]: values })} />
                  {needsImport ? <Link className={styles.hint} to="/tooling?language=java&skill=modernization">Open modernization Git source</Link>
                    : !catalog.loading && !group?.skills.length &&
                    <Link className={styles.hint} to={`/tooling?language=${encodeURIComponent(language)}`}>Configure skills for {label}</Link>}
                </div>
                <div className={styles.field}>
                  <Dropdown label="MCP servers" scope={label}
                    options={[{ id: "", label: "Without MCP" }, ...(tooling?.mcpServers ?? []).filter((server) => server.connectable)
                      .map((server) => ({ id: server.name, label: server.displayName || server.name,
                        detail: [...(server.port ? [`Port ${server.port}`] : []), ...server.tools.map(toolLabel)].join(" · ") }))]}
                    selected={languageMcp[language] ?? [""]}
                    change={(values) => set("languageMcp", { ...languageMcp, [language]: values })} />
                  {!!tooling?.mcpServers.some((server) => server.connectable) &&
                    <span className={styles.hint}>MCP uses Codex CLI. Start local JARs in <Link to="/tooling">Skills / MCP / Tools</Link>.</span>}
                </div>
                {!!tooling?.tools.length && <PlannedField label="Additional tools" value="Default tools" language={label}
                  options={tooling.tools.map(toolLabel)} />}
                <PlannedField label="Custom instructions" value="Default" language={label} />
              </div>
            </fieldset>
          );
        })}
      </div>
      <div className={styles.sweepOptions}>
        <label><input type="checkbox" checked={!!value.factorialSkills}
          onChange={(event) => set("factorialSkills", event.target.checked)} />Full factorial skills</label>
        <label><input type="checkbox" checked={!!value.factorialMcp}
          onChange={(event) => set("factorialMcp", event.target.checked)} />Full factorial MCP servers</label>
      </div>
      <p className={styles.hint}>A full factorial sweep includes none, each selected option alone, and every combination within each language.</p>
    </section>

    <section className={styles.section}>
      <h2>Coding agents</h2>
      <Dropdown label="Agents" options={agentOptions} selected={agents} change={(value) => set("agents", value)} />
      <div className={styles.configurations}>
        {agents.map((id) => {
          const agent = catalog.agents.find((item) => item.agent === id);
          return <AgentModels key={id} name={agent?.displayName || (id === "codex" ? "Codex CLI" : id)}
            options={agent?.suggestedModels || []} selected={agentModels[id] ?? [defaultModel.id]}
            change={(models) => set("agentModels", { ...agentModels, [id]: models })} />;
        })}
      </div>
      <Link className={styles.settingsLink} to="/agents">Agent settings and authentication</Link>
    </section>

    <section className={styles.section}>
      {comparison ? <NumberField label="Minimum desired runs per parameter combination" value={repetitions}
        change={(value) => set("repetitions", value)} /> : <>
        <h2>Execution controls</h2>
        <div className={styles.fields}>
          <NumberField label="Repetitions per combination" value={repetitions} change={(value) => set("repetitions", value)} />
          <NumberField label="Max minutes per run" value={timeout} change={(value) => set("timeout", value)} />
          <NumberField label="Parallel runs" value={concurrency} change={(value) => set("concurrency", value)} />
          <NumberField label="Max minutes for the whole batch" value={batchTimeout} change={(value) => set("batchTimeout", value)} optional />
        </div>
      </>}
      <details className={styles.advanced}>
        <summary>Tooling profile</summary>
        <Dropdown label="Tooling profile" options={catalog.profiles} selected={toolingProfiles} change={(value) => set("toolingProfiles", value)} />
      </details>
    </section>

  </fieldset>;
}

function Dropdown({ label, scope, options, groups, selected, change }: {
  label: string; scope?: string; options: Option[]; selected: string[]; change: (ids: string[]) => void;
  groups?: Array<{ id: string; label: string; options: Option[] }>;
}) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const id = useId();
  const accessibleName = scope ? scope + " " + label : label;
  const available = options.filter((option) => !option.disabled);
  const selectedCount = available.filter((option) => selected.includes(option.id)).length;
  const picked = selected.map((value) => options.find((option) => option.id === value)
    || { id: value, label: value || (label === "MCP servers" ? "Without MCP" : defaultModel.label) });
  const toggle = (value: string) => change(selected.includes(value)
    ? selected.filter((item) => item !== value) : [...selected, value]);
  function renderOption(option: Option) {
    return <button key={option.id} type="button" className={styles.option} aria-pressed={selected.includes(option.id)}
      disabled={option.disabled} data-parameter-tone={parameterTone(option.id || option.label)} onClick={() => toggle(option.id)}>
      {option.label}{option.detail && <small>{option.detail}</small>}
    </button>;
  }

  useEffect(() => {
    if (!open) return;
    function closeOutside(event: MouseEvent) {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    }
    function onEscape(event: KeyboardEvent) {
      if (event.key === "Escape" && root.current?.contains(document.activeElement)) {
        setOpen(false);
        trigger.current?.focus();
      }
    }
    document.addEventListener("click", closeOutside);
    document.addEventListener("keydown", onEscape);
    return () => {
      document.removeEventListener("click", closeOutside);
      document.removeEventListener("keydown", onEscape);
    };
  }, [open]);

  return (
    <div className={styles.dropdown} ref={root}>
      <span className={styles.label}>{label}</span>
      <button ref={trigger} className={styles.trigger} type="button" aria-label={accessibleName}
        aria-describedby={id + "-count"} aria-expanded={open} aria-controls={open ? id : undefined} onClick={() => setOpen(!open)}>
        <span id={id + "-count"}>{selectedCount} of {available.length} selected</span>
        <span className={styles.chevron} aria-hidden="true" />
      </button>
      {picked.length > 0 && <ul aria-label={"Selected " + accessibleName.toLowerCase()} className={styles.chips}>
        {picked.map((option) => <li key={option.id} className={styles.chip} data-parameter-tone={parameterTone(option.id || option.label)}>
          {option.label}
          <button type="button" onClick={() => toggle(option.id)} aria-label={"Remove " + option.label}>×</button>
        </li>)}
      </ul>}
      {open && <div id={id} role="group" aria-label={accessibleName + " options"} className={styles.options}>
        {options.length === 0 && <p className={styles.hint}>No options available</p>}
        {groups ? groups.map((group) => <details key={group.id} className={styles.optionGroup}>
          <summary>{group.label}</summary>
          {group.options.map(renderOption)}
        </details>) : options.map(renderOption)}
      </div>}
    </div>
  );
}

function AgentModels({ name, options, selected, change }: {
  name: string; options: string[]; selected: string[]; change: (values: string[]) => void;
}) {
  const [custom, setCustom] = useState("");
  const values = [...new Set([...options, ...selected])].filter(Boolean);
  function addModel() {
    const model = custom.trim();
    if (!model) return;
    change([...new Set([...selected, model])]);
    setCustom("");
  }
  return (
    <div className={styles.model}>
      <Dropdown label={name + " models"} options={[defaultModel, ...values.map((value) => ({ id: value, label: value }))]}
        selected={selected} change={change} />
      <details className={styles.advanced}>
        <summary>Custom model</summary>
        <div className={styles.customModel}>
          <input className={styles.input} aria-label={"Custom model for " + name}
            value={custom} onChange={(event) => setCustom(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === "Enter") {
                event.preventDefault();
                addModel();
              }
            }} />
          <button type="button" className={styles.subtleButton} disabled={!custom.trim()} onClick={addModel}>Add model</button>
        </div>
      </details>
    </div>
  );
}

function PlannedField({ label, value, language, options = [] }: {
  label: string; value: string; language: string; options?: string[];
}) {
  const accessibleName = label.startsWith(language + " ") ? label : language + " " + label;
  return (
    <div className={styles.field}>
      <label className={styles.field}>
        <span className={styles.label}>{label} <small>Coming soon</small></span>
        <select aria-label={accessibleName} value={value} className={styles.input} disabled>
          <option>{value}</option>
          {[...new Set(options)].filter((option) => option !== value).map((option) => <option key={option}>{option}</option>)}
        </select>
      </label>
      {options.length > 0 && <details className={styles.advanced}>
        <summary>Configured choices</summary>
        <ul>{[...new Set(options)].map((option) => <li key={option}>{option}</li>)}</ul>
      </details>}
    </div>
  );
}

function NumberField({ label, value, change, optional = false }: {
  label: string; value: string; change: (next: string) => void; optional?: boolean;
}) {
  return (
    <label className={styles.field}>
      <span className={styles.label}>{label}</span>
      <input className={styles.input} type="number" min={1} step={1} required={!optional}
        value={value} placeholder={optional ? "No limit" : undefined}
        onChange={(event) => change(event.target.value)} />
    </label>
  );
}

function positiveWholeNumber(value: string) {
  return /^\d+$/.test(value) && Number.isSafeInteger(Number(value)) && Number(value) > 0 && Number(value) <= 2147483647;
}
