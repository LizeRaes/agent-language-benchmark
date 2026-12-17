import type { ContextSummary } from "../components/ExperimentContext";

export type Parameter = { id: string; label: string; within?: string };
export type ParameterLevel = { key: string; label: string };
export type OverviewRun = {
  id: string; label: string; status: string; included: boolean;
  parameters: Partial<Record<string, ParameterLevel>>; metrics: Record<string, number>;
};
export type OverviewMetric = { id: string; label: string; higherBetter: boolean; ratioOk: boolean };
export type Candidate = Omit<OverviewRun, "metrics" | "included">;
export type AnalysisSettings = {
  variables?: string[] | null; poolVersions?: boolean | null;
  poolJdkVersions?: boolean | null; poolCliVersions?: boolean | null;
  versionGroups?: Partial<Record<"jdk" | "agentVersion", { members: string[] }[]>>;
};
export type OverviewData = { parameters: Parameter[]; runs: OverviewRun[]; candidates: Candidate[]; metrics: OverviewMetric[];
  excludedForTimeout: number; analysis?: AnalysisSettings; plannedVariables?: string[] };

export const plannedInputs = [
  { id: "task", label: "Task", field: "taskId" },
  { id: "language", label: "Language", field: "language" },
  { id: "agent", label: "Coding agent", field: "agent" },
  { id: "model", label: "Model", field: "model" },
  { id: "skill", label: "Skill", field: "skillId" },
  { id: "mcp", label: "MCP server", field: "mcp" },
  { id: "tooling", label: "Tooling profile", field: "toolingProfile" }
];

export function inferVariables(axes: Parameter[], planned: string[] = []) {
  const selected = planned.length ? planned : plannedInputs.map(({ id }) => id);
  return axes.filter(({ id }) => selected.includes(id)).map(({ id }) => id);
}

export function heatmapVariables(varying: Parameter[], chosen: string[], priority: string[]) {
  const rank = new Map(priority.map((id, index) => [id, index]));
  const interest = new Set(chosen);
  const ordered = [...varying].sort((a, b) => (rank.get(a.id) ?? priority.length) - (rank.get(b.id) ?? priority.length));
  return [...ordered.filter(({ id }) => interest.has(id)), ...ordered.filter(({ id }) => !interest.has(id))].slice(0, 2);
}

export const versionParameters = ["jdk", "agentVersion"] as const;
export type VersionParameter = typeof versionParameters[number];
export const versionPoolingField = { jdk: "poolJdkVersions", agentVersion: "poolCliVersions" } as const;

export function automaticVersionPooling(settings: AnalysisSettings | undefined, parameter: VersionParameter) {
  return settings?.[versionPoolingField[parameter]] ?? settings?.poolVersions ?? true;
}

function versionFamily(parameter: VersionParameter, level: ParameterLevel) {
  if (parameter === "jdk") return /^(?:1\.)?(\d+)(?:\.|-|$)/.exec(level.label)?.[1];
  const release = /(?:^|\s)v?(\d+\.\d+)\.\d+(?=$|\s|\()/.exec(level.label)?.[1];
  return release && `${level.key.split(":", 1)[0]} ${release}.x`;
}

export function poolVersionLevels(data: OverviewData) {
  const replacements = new Map<string, Map<string, ParameterLevel>>();
  const summary: Array<{ parameter: string; label: string; members: string[] }> = [];
  for (const id of versionParameters) {
    const levels = levelsFor(data.runs, id);
    const lookup = new Map(levels.map((level) => [level.key, level]));
    const replacementsForParameter = new Map<string, ParameterLevel>();
    replacements.set(id, replacementsForParameter);
    const name = data.parameters.find((parameter) => parameter.id === id)?.label ?? id;
    function addPool(label: string, members: ParameterLevel[]) {
      if (members.length < 2) return;
      const pooled = { key: JSON.stringify(["pool", ...members.map(({ key }) => key).sort()]), label: `${label} (pooled)` };
      members.forEach(({ key }) => replacementsForParameter.set(key, pooled));
      summary.push({ parameter: name, label, members: members.map((level) => level.label) });
    }
    const custom = data.analysis?.versionGroups?.[id] ?? [];
    custom.forEach(({ members }, index) => {
      const known = members.flatMap((key) => lookup.get(key) ?? []);
      addPool(`Group ${index + 1}`, known);
    });
    if (automaticVersionPooling(data.analysis, id)) {
      const explicit = new Set(custom.flatMap(({ members }) => members));
      const families = new Map<string, ParameterLevel[]>();
      for (const level of levels) {
        if (explicit.has(level.key)) continue;
        const family = versionFamily(id, level);
        if (family) families.set(family, [...(families.get(family) ?? []), level]);
      }
      families.forEach((members, family) => addPool(family, members));
    }
  }
  function apply<T extends Pick<OverviewRun, "parameters">>(run: T): T {
    const parameters = { ...run.parameters };
    for (const id of versionParameters) {
      const key = parameters[id]?.key;
      const pooled = key && replacements.get(id)?.get(key);
      if (pooled) parameters[id] = pooled;
    }
    return { ...run, parameters };
  }
  return { data: { ...data, runs: data.runs.map(apply), candidates: data.candidates.map(apply) }, summary };
}

type Bin = { levels: ParameterLevel[]; runs: OverviewRun[] };
export type Point = Bin & { value: number | null; n: number; measured: number };
export const COST = "cost.list_price_cents";
const UNKNOWN = { key: "", label: "Unknown" };

export function levelsFor(runs: OverviewRun[], id: string) {
  const values = new Map<string, ParameterLevel>();
  runs.forEach((run) => {
    const level = run.parameters[id];
    if (level && !values.has(level.key)) values.set(level.key, level);
  });
  return [...values.values()].sort((a, b) => Number(b.key === "without") - Number(a.key === "without") ||
    a.label.localeCompare(b.label, undefined, { numeric: true }) || a.key.localeCompare(b.key));
}

export function overviewContext(data: OverviewData): ContextSummary {
  const context: ContextSummary = { fixed: [], varying: [], incomplete: [] };
  for (const parameter of data.parameters) {
    const known = levelsFor(data.runs, parameter.id);
    const applicable = data.runs.filter((run) => parameter.id === "jdk" ? run.parameters.language?.key === "java" :
      parameter.id === "otherRuntime" ? ["python", "typescript", "javascript"].includes(run.parameters.language?.key ?? "") : true);
    const incomplete = applicable.some((run) => !run.parameters[parameter.id]);
    if (incomplete && (known.length > 0 || ["skill", "mcp", "jdk"].includes(parameter.id))) context.incomplete.push(parameter.label);
    if (!known.length) continue;
    (known.length === 1 ? context.fixed : context.varying).push({
      label: parameter.label, values: known.map((level) => level.label), incomplete
    });
  }
  return context;
}

export function chartAxes(data: OverviewData) {
  return data.parameters.filter((parameter) => {
    if (!parameter.within) return levelsFor(data.runs, parameter.id).length > 1;
    const owners = levelsFor(data.runs, parameter.within);
    return owners.some(({ key }) =>
      levelsFor(data.runs.filter((run) => run.parameters[parameter.within!]?.key === key), parameter.id).length > 1);
  });
}

export function combinations(data: OverviewData) {
  const byKey = new Map<string, OverviewRun[]>();
  for (const run of data.runs) {
    const key = JSON.stringify(data.parameters.map(({ id }) => run.parameters[id]?.key ?? null));
    const items = byKey.get(key);
    if (items) items.push(run);
    else byKey.set(key, [run]);
  }
  return [...byKey.entries()].map(([key, runs]) => ({ key, runs }));
}

function binsFor(runs: OverviewRun[], axes: Parameter[]) {
  const levels = axes.map(({ id }) => levelsFor(runs, id));
  const combinations = levels.reduce<ParameterLevel[][]>(
    (current, next) => current.flatMap((previous) => next.map((level) => [...previous, level])), [[]]);
  return combinations.map((levels) => ({
    levels, runs: runs.filter((run) => axes.every(({ id }, index) => run.parameters[id]?.key === levels[index].key))
  }));
}

function strataFor(runs: OverviewRun[], controls: Parameter[], metric: OverviewMetric) {
  const strata = new Map<string, number[]>();
  for (const run of runs) {
    const keys = controls.map(({ id }) => run.parameters[id]?.key ?? (
      id === "jdk" && run.parameters.language?.key !== "java" ||
      id === "otherRuntime" && run.parameters.language?.key === "java" ? "n/a" : null));
    if (keys.includes(null)) continue;
    const value = run.metrics[metric.id];
    const key = JSON.stringify(keys);
    const previous = strata.get(key);
    if (previous) previous.push(value);
    else strata.set(key, [value]);
  }
  return strata;
}

const mean = (values: number[]) => values.reduce((total, value) => total + value, 0) / values.length;

export function comparisonPoints(runs: OverviewRun[], axes: Parameter[], controls: Parameter[], metric: OverviewMetric,
  adjusted: boolean, baselineIndex: number, explicitLevels?: ParameterLevel[]) {
  const bins = explicitLevels && axes.length === 1
    ? explicitLevels.map((level) => ({ levels: [level], runs: runs.filter((run) => run.parameters[axes[0].id]?.key === level.key) }))
    : binsFor(runs, axes);
  const measured = bins.map((bin) => bin.runs.filter((run) => run.included && Number.isFinite(run.metrics[metric.id])));
  const strata = measured.map((runs) => strataFor(runs, controls, metric));
  const baseline = explicitLevels ? baselineIndex :
    measured[baselineIndex]?.length ? baselineIndex : measured.findIndex((bin) => bin.length);
  const other = strata.filter((_, index) => measured[index].length);
  const base = strata[baseline];
  const shared = !base || other.length < 2 ? [] : [...base.keys()].filter((key) => other.every((bin) => {
    const values = bin.get(key);
    return values && (!metric.ratioOk || mean(values) > 0);
  }));
  const points: Point[] = bins.map((bin, index) => {
    const raw = measured[index];
    if (!adjusted) return { ...bin, measured: raw.length, n: raw.length,
      value: raw.length ? mean(raw.map((run) => run.metrics[metric.id])) : null };
    if (!raw.length || !shared.length) return { ...bin, measured: raw.length, n: 0, value: null };
    const differences = shared.map((key) => {
      const current = mean(strata[index].get(key)!);
      const reference = mean(base.get(key)!);
      return metric.ratioOk ? Math.log(current / reference) : current - reference;
    });
    const delta = mean(differences);
    return { ...bin, measured: raw.length, n: shared.reduce((n, key) => n + strata[index].get(key)!.length, 0),
      value: metric.ratioOk ? 100 * Math.expm1(delta) :
        (metric.id === "success_rate" || metric.id === "build.success" ? 100 * delta : delta) };
  });
  const references = shared.map((key) => mean(base.get(key)!));
  const baselineValue = adjusted
    ? references.length ? (metric.ratioOk
      ? Math.exp(mean(references.map((value) => Math.log(value)))) : mean(references)) : null
    : measured[baseline]?.length ? mean(measured[baseline].map((run) => run.metrics[metric.id])) : null;
  return { points, baseline, baselineValue, shared: shared.length };
}

export function comparisonHeatmap(runs: OverviewRun[], axes: Parameter[], metric: OverviewMetric,
  adjusted: boolean, reference: number, controls: Parameter[] = []) {
  const rows = levelsFor(runs, axes[0].id);
  const columns = levelsFor(runs, axes[1].id);
  const baseline = reference >= 0 ? reference : rows.findIndex((level) => runs.some((run) =>
    run.parameters[axes[0].id]?.key === level.key && run.included && Number.isFinite(run.metrics[metric.id])));
  const sets = columns.map((column) => {
    const cohort = runs.filter((run) => run.parameters[axes[1].id]?.key === column.key);
    const estimate = comparisonPoints(cohort, [axes[0]], controls, metric, adjusted, baseline, rows);
    return { ...estimate, column };
  });
  const points = rows.flatMap((_, index) => sets.map(({ points, column }) => ({
    ...points[index], levels: [...points[index].levels, column]
  })));
  const measuredRows = rows.map((_, index) => index).filter((index) => sets.some((set) => set.points[index].measured > 0));
  const sharedColumns = adjusted && measuredRows.length >= 2
    ? sets.filter((set) => measuredRows.every((index) => set.points[index].value != null)) : [];
  const aggregate: Point[] = rows.map((row, index) => {
    const contributors = sharedColumns.map((set) => set.points[index]).filter((point) => point.value != null);
    const values = contributors.map((point) => point.value!);
    return {
      levels: [row], runs: contributors.flatMap((point) => point.runs),
      value: !values.length ? null : metric.ratioOk
        ? 100 * Math.expm1(mean(values.map((value) => Math.log1p(value / 100)))) : mean(values),
      n: contributors.reduce((total, point) => total + point.n, 0),
      measured: sets.reduce((total, set) => total + set.points[index].measured, 0)
    };
  });
  return { points, baseline, baselineValue: null, shared: sets.filter((set) => set.shared > 0).length, aggregate,
    references: rows.map((row) => row.label),
    columnBaselines: sets.map((set) => ({ column: set.column.key, value: set.baselineValue })) };
}

export function runParameterLabel(run: Pick<OverviewRun, "parameters">, parameter: Parameter) {
  if (parameter.id === "jdk" && run.parameters.language?.key !== "java" ||
      parameter.id === "otherRuntime" && run.parameters.language?.key === "java") return "—";
  return (run.parameters[parameter.id] ?? UNKNOWN).label;
}
