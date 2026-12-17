import { useEffect, useRef, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { comparisonTitle, getJson, postJson, putJson, type ExperimentRow, type RunRow } from "../api";
import {
  DEFAULT_HEAT_METRIC,
  DEFAULT_QUERY,
  PRESETS,
  categoryLabel,
  heatMetricFromSearch,
  queryFromSearch,
  queryToSearch,
  type AnalyzeQuery,
  type AnalyzeReport
} from "../comparison";
import { evidenceLevel, evidenceLine } from "../comparison/findings";
import { languageName, shortAgent } from "../tags";
import { useDropdown } from "../components/useDropdown";
import { DatasetPanel } from "./comparison/DatasetPanel";
import { ExplorePanel } from "./comparison/ExplorePanel";
import { ConfigurationOverview } from "./comparison/ConfigurationOverview";
import { RunsPanel } from "./comparison/RunsPanel";
import { PerformancePanel } from "./performance/PerformancePanel";

type Tab = "overview" | "explore" | "dataset" | "runs" | "performance";

export default function ComparisonWorkspace({ comparisonId }: { comparisonId: string }) {
  const [searchParams, setSearchParams] = useSearchParams();
  const fromUrl = queryFromSearch(searchParams);
  const [experiment, setExperiment] = useState<ExperimentRow | null>(null);
  const [allRuns, setAllRuns] = useState<RunRow[]>([]);
  const [report, setReport] = useState<AnalyzeReport | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [revision, refreshMembership] = useState(0);
  const [advanced, setAdvanced] = useState(false);
  const [editing, setEditing] = useState(false);
  const [savingMeta, setSavingMeta] = useState(false);
  const [metaError, setMetaError] = useState("");
  const { open: menuOpen, setOpen: setMenuOpen, root: menuRoot, trigger: menuTrigger } = useDropdown();
  const [tab, setTab] = useState<Tab>((fromUrl.tab as Tab) || "overview");
  const [focusMetric, setFocusMetric] = useState(() => heatMetricFromSearch(searchParams));
  const [valueMode, setValueMode] = useState<"adjusted" | "raw">((searchParams.get("mode") as "adjusted" | "raw") || "adjusted");
  const [newName, setNewName] = useState("");
  const [newDescription, setNewDescription] = useState("");
  const [query, setQuery] = useState<AnalyzeQuery>(() => ({
    ...DEFAULT_QUERY,
    ...pickQuery(fromUrl)
  }));
  const hydrated = useRef("");
  const seenComparison = useRef<string | null>(null);

  useEffect(() => {
    const switched = seenComparison.current != null && seenComparison.current !== comparisonId;
    seenComparison.current = comparisonId;
    setFocusMetric(switched ? DEFAULT_HEAT_METRIC : heatMetricFromSearch(searchParams));
    if (switched) setTab("overview");
  }, [comparisonId]);

  useEffect(() => {
    let cancelled = false;
    async function load() {
      const [detail, runs] = await Promise.all([
        getJson<ExperimentRow>(`/api/comparisons/${comparisonId}`).catch(() => null),
        getJson<RunRow[]>(`/api/runs?comparisonId=${encodeURIComponent(comparisonId)}`).catch(() => [] as RunRow[])
      ]);
      if (cancelled) return;
      setExperiment(detail);
      setAllRuns(runs);
      setLoaded(true);
      if (detail && hydrated.current !== detail.id) {
        hydrated.current = detail.id;
        setNewName(detail.name || "");
        setNewDescription(detail.description || "");
      }
    }
    load();
    return () => {
      cancelled = true;
    };
  }, [comparisonId, revision]);

  useEffect(() => {
    let cancelled = false;
    postJson<AnalyzeReport>(`/api/comparisons/${comparisonId}/analyze`, query)
      .then((next) => {
        if (cancelled) return;
        setReport(next);
        setError(null);
      })
      .catch((e) => {
        if (!cancelled) setError(e instanceof Error ? e.message : String(e));
      });
    return () => {
      cancelled = true;
    };
  }, [comparisonId, query, revision]);

  useEffect(() => {
    setSearchParams(queryToSearch(query, focusMetric, {
      tab,
      mode: valueMode
    }), { replace: true });
  }, [query, focusMetric, tab, valueMode, setSearchParams]);

  if (!loaded) return <p className="lede">Loading comparison…</p>;
  if (!experiment) {
    return (
      <div>
        <p className="lede"><Link to="/results">Comparisons</Link></p>
        <h1>Comparison not found</h1>
        <p className="lede">It may have been an automatic batch copy that was removed. Build a comparison from the Runs page.</p>
      </div>
    );
  }

  const detail = experiment;
  const agents = unique(allRuns.map((run) => run.agent));
  const languages = unique(allRuns.map((run) => run.languageKey || run.language));
  const categories = unique(allRuns.map((run) => run.category));
  const tasks = unique(allRuns.map((run) => run.task_id));

  async function saveComparison(action: () => Promise<ExperimentRow>) {
    setSavingMeta(true);
    setMetaError("");
    try {
      const updated = await action();
      setExperiment(updated);
      setNewName(updated.name || "");
      setNewDescription(updated.description || "");
      setEditing(false);
    } catch (failure) {
      setMetaError(failure instanceof Error ? failure.message : String(failure));
    } finally {
      setSavingMeta(false);
    }
  }

  function saveMeta() {
    return saveComparison(() => postJson<ExperimentRow>(`/api/comparisons/${comparisonId}/rename`, {
      name: newName.trim(),
      description: newDescription.trim()
    }));
  }

  function savePreferences(preferences: { favorite?: boolean; archived?: boolean }) {
    return saveComparison(() => putJson<ExperimentRow>(`/api/comparisons/${comparisonId}/preferences`, preferences));
  }

  function patch(partial: Partial<AnalyzeQuery>) {
    setQuery((current) => ({ ...current, ...partial }));
  }

  function applyPreset(id: string) {
    const preset = PRESETS.find((item) => item.id === id);
    if (!preset) return;
    const next = { ...query, ...pickQuery(preset.patch) };
    if (preset.id === "lang-for-agent" && next.agents.length === 0 && agents.length === 1) {
      next.agents = agents;
    }
    if (preset.id === "agent-for-lang" && next.languages.length === 0 && languages.length === 1) {
      next.languages = languages;
    }
    setQuery(next);
    if (preset.patch.focusMetric) setFocusMetric(preset.patch.focusMetric);
  }

  function inspectCombo(agent: string, language: string) {
    setQuery((current) => ({ ...current, agents: [agent], languages: [language] }));
    setTab("runs");
  }

  const title = comparisonTitle(detail);

  return (
    <div className="compare-page">
      <header className="compare-head">
        <div className="compare-head-row">
          <p className="crumb"><Link to="/results">Comparisons</Link> / Results</p>
          <div className="head-actions">
            {editing ? (
              <form className="edit-pop" onSubmit={(event) => {
                event.preventDefault();
                if (newName.trim() && !savingMeta) void saveMeta();
              }}>
                <input value={newName} onChange={(e) => setNewName(e.target.value)} placeholder="Comparison name" />
                <textarea value={newDescription} onChange={(e) => setNewDescription(e.target.value)} placeholder="Description (optional)" />
                <div className="row">
                  <button type="submit" disabled={!newName.trim() || savingMeta}>Save</button>
                  <button type="button" className="secondary" disabled={savingMeta} onClick={() => setEditing(false)}>Cancel</button>
                </div>
              </form>
            ) : (
              <button className="icon-btn" aria-label="Edit comparison name and description" title="Edit name and description"
                disabled={savingMeta} onClick={() => setEditing(true)}>✎</button>
            )}
            <button type="button" className={`icon-btn${detail.favorite ? " favorite-star" : ""}`}
              title={detail.favorite ? "Remove from favorites" : "Add to favorites"} aria-label="Favorite comparison"
              aria-pressed={!!detail.favorite} disabled={savingMeta || editing}
              onClick={() => void savePreferences({ favorite: !detail.favorite })}>{detail.favorite ? "★" : "☆"}</button>
            <a className="icon-btn" href={`/api/export?comparisonId=${comparisonId}&format=csv`} title="Export CSV">↓</a>
            <div className="menu-wrap" ref={menuRoot}>
              <button ref={menuTrigger} type="button" className="icon-btn" onClick={() => setMenuOpen((value) => !value)} title="More actions"
                aria-label="More actions" aria-expanded={menuOpen}>⋯</button>
              {menuOpen && (
                <div className="menu" onClick={(event) => {
                  if (!(event.target as Element).closest("a, button:enabled")) return;
                  setMenuOpen(false);
                  menuTrigger.current?.focus();
                }}>
                  <a href={`/api/export?comparisonId=${comparisonId}&format=json`}>Export runs JSON</a>
                  <a href={`/api/export?comparisonId=${comparisonId}&format=csv`}>Export runs CSV</a>
                  <button type="button" onClick={() => downloadJson(`${comparisonId}-analysis.json`, report)}>Export analysis JSON</button>
                  <button type="button" onClick={() => { setQuery({ ...DEFAULT_QUERY }); setFocusMetric(DEFAULT_HEAT_METRIC); }}>Reset configuration</button>
                  <button type="button" disabled={savingMeta || editing}
                    onClick={() => void savePreferences({ archived: !detail.archived })}>
                    {detail.archived ? "Restore comparison" : "Archive comparison"}
                  </button>
                </div>
              )}
            </div>
          </div>
        </div>
        <h1>{title}</h1>
        <p className="summary-line">
          {detail.archived && <span className="badge muted">Archived</span>}
          {report && tab !== "overview" ? evidenceLine(report) : `${allRuns.length} runs`}
          {report && tab !== "overview" ? <span className={`badge ${evidenceLevel(report) === "Low evidence" ? "warn" : "muted"}`}>{evidenceLevel(report)}</span> : null}
          {experiment.description ? <span className="muted"> · {experiment.description}</span> : null}
        </p>
      </header>
      {metaError && <p className="notice bad" role="alert">{metaError}</p>}

      {tab !== "overview" && <div className="filter-toolbar">
        <FilterMenu label="Task" values={query.categories} options={categories} display={categoryLabel} onChange={(categories) => patch({ categories })} />
        <FilterMenu label="Agents" values={query.agents} options={agents} display={shortAgent} onChange={(agents) => patch({ agents })} />
        <FilterMenu label="Languages" values={query.languages} options={languages} display={languageName} onChange={(languages) => patch({ languages })} />
        {tasks.length > 1 && (
          <FilterMenu label="Tasks" values={query.taskIds} options={tasks} display={(id) => id} onChange={(taskIds) => patch({ taskIds })} />
        )}
        <FilterMenu
          label="Track"
          values={query.performanceTracks}
          options={["out_of_the_box", "agent_optimized"]}
          display={trackLabel}
          onChange={(performanceTracks) => patch({ performanceTracks })}
        />
        <label className="filter-inline">
          Compare
          <select value={query.compare} onChange={(e) => patch({ compare: e.target.value, controls: [] })}>
            <option value="language">Language</option>
            <option value="agent">Agent</option>
            <option value="agent_language">Agent × language</option>
            <option value="category">Task type</option>
            <option value="model">Model</option>
            <option value="performance_track">Performance track</option>
          </select>
        </label>
        <label className="filter-inline">
          Results
          <select value={valueMode} onChange={(e) => setValueMode(e.target.value as "adjusted" | "raw")}>
            <option value="adjusted">Adjusted</option>
            <option value="raw">Raw pooled</option>
          </select>
        </label>
        <button className="secondary compact" onClick={() => setAdvanced((value) => !value)}>{advanced ? "Hide stats" : "Stats"}</button>
      </div>}

      {tab !== "overview" && advanced && (
        <div className="advanced-panel">
          <div className="preset-row">
            {PRESETS.map((preset) => (
              <button key={preset.id} className="secondary preset" onClick={() => applyPreset(preset.id)}>{preset.label}</button>
            ))}
          </div>
          <div className="cfg-grid">
            <label>Control dimensions
              <select multiple value={query.controls} onChange={(e) => patch({ controls: selected(e.target) })}>
                <option value="agent">Agent</option>
                <option value="language">Language</option>
                <option value="task_id">Benchmark task</option>
                <option value="category">Task type</option>
                <option value="model">Model</option>
                <option value="performance_track">Performance track</option>
              </select>
            </label>
            <label>Weighting
              <select value={query.weighting} onChange={(e) => patch({ weighting: e.target.value })}>
                <option value="equal_task">Equal benchmark task</option>
                <option value="equal_strata">Equal shared stratum</option>
                <option value="hierarchical">Equal task type, then task</option>
                <option value="custom_category">Custom task-type workload</option>
                <option value="pooled_observed">Pooled observed workload</option>
              </select>
            </label>
            <label>Common support
              <select value={query.commonSupport} onChange={(e) => patch({ commonSupport: e.target.value })}>
                <option value="intersection">Intersection of shared strata</option>
                <option value="none">Do not restrict (raw only; adjusted still requires shared strata)</option>
              </select>
            </label>
            <label>Baseline
              <select value={query.baseline} onChange={(e) => patch({ baseline: e.target.value })}>
                <option value="">None</option>
                {(report?.groups ?? []).map((group) => <option key={group.key} value={group.key}>{group.label}</option>)}
              </select>
            </label>
            <label>Outcome filter
              <select value={query.outcome} onChange={(e) => patch({ outcome: e.target.value })}>
                <option value="all">All eligible attempts</option>
                <option value="successful">Successful implementations only</option>
                <option value="failed">Failed attempts only</option>
              </select>
            </label>
            <label className="inline"><input type="checkbox" checked={query.includeInfrastructure} onChange={(e) => patch({ includeInfrastructure: e.target.checked })} /> Include infrastructure failures</label>
            <label className="inline"><input type="checkbox" checked={query.includeInvalid} onChange={(e) => patch({ includeInvalid: e.target.checked })} /> Include invalid (credit/auth) runs</label>
          </div>
          {query.weighting === "custom_category" && (
            <div className="cfg-grid" style={{ marginTop: 12 }}>
              {categories.map((category) => (
                <label key={category}>{categoryLabel(category)} weight
                  <input className="plain-number" value={query.categoryWeights[category] ?? ""} placeholder="e.g. 0.6"
                    onChange={(e) => patch({ categoryWeights: { ...query.categoryWeights, [category]: Number(e.target.value) } })} />
                </label>
              ))}
            </div>
          )}
          {report && <p className="caption">{report.weightingNote} Method {report.methodVersion}.</p>}
        </div>
      )}

      <div className="compare-tabs" role="tablist">
        {([
          ["overview", "Overview"],
          ["explore", "Explore"],
          ["dataset", "Dataset"],
          ["runs", "Runs"],
          ["performance", "Performance"]
        ] as Array<[Tab, string]>).map(([id, label]) => (
          <button key={id} type="button" role="tab" aria-selected={tab === id} className={tab === id ? "on" : ""} onClick={() => setTab(id)}>{label}</button>
        ))}
      </div>

      {error && <div className="notice bad">{error}</div>}
      {tab === "overview" && (
        <ConfigurationOverview key={comparisonId} comparisonId={comparisonId} revision={revision}
          onAdded={() => refreshMembership((current) => current + 1)} />
      )}
      {tab === "explore" && report && (
        <ExplorePanel
          report={report}
          groups={report.groups}
          focusMetric={focusMetric}
          setFocusMetric={setFocusMetric}
          valueMode={valueMode}
        />
      )}
      {tab === "dataset" && report && (
        <DatasetPanel report={report} onCell={inspectCombo} />
      )}
      {tab === "runs" && (
        <RunsPanel
          runs={allRuns}
          report={report}
          agentFilter={query.agents}
          languageFilter={query.languages}
        />
      )}
      {tab === "performance" && (
        <PerformancePanel
          scope={{ comparisonId }}
          embedded
          onMeasured={() => {
            postJson<AnalyzeReport>(`/api/comparisons/${comparisonId}/analyze`, query)
              .then(setReport)
              .catch((e) => setError(e instanceof Error ? e.message : String(e)));
          }}
        />
      )}
    </div>
  );
}

function FilterMenu({
  label,
  values,
  options,
  display,
  onChange
}: {
  label: string;
  values: string[];
  options: string[];
  display: (id: string) => string;
  onChange: (values: string[]) => void;
}) {
  const { open, setOpen, root, trigger } = useDropdown();
  const selectedIds = values.length === 0 ? options : values;
  const summary = selectedIds.length === 0
    ? "None"
    : selectedIds.length <= 2
      ? selectedIds.map(display).join(", ")
      : values.length === 0 || selectedIds.length === options.length
        ? `All ${options.length}`
        : `${selectedIds.length} selected`;

  return (
    <div ref={root} className={`filter-menu${open ? " open" : ""}`}>
      <button ref={trigger} type="button" className="filter-menu-toggle" aria-expanded={open} onClick={() => setOpen((current) => !current)}>
        {label}: {summary}
      </button>
      {open ? (
        <div className="filter-menu-body">
          <button type="button" className="text-btn" onClick={() => onChange([])}>All</button>
          {options.map((option) => {
            const selectedSet = values.length === 0 ? options : values;
            const checked = selectedSet.includes(option);
            return (
              <label key={option} className="inline">
                <input
                  type="checkbox"
                  checked={checked}
                  onChange={() => {
                    const current = values.length === 0 ? options : values;
                    const next = checked ? current.filter((item) => item !== option) : [...current, option];
                    onChange(next.length === options.length ? [] : next);
                  }}
                />
                {display(option)}
              </label>
            );
          })}
        </div>
      ) : null}
    </div>
  );
}

function selected(select: HTMLSelectElement): string[] {
  return Array.from(select.selectedOptions).map((option) => option.value);
}

function trackLabel(id: string): string {
  switch (id) {
    case "out_of_the_box": return "Out of the box";
    case "optimized_runtime": return "Optimized runtime";
    case "agent_optimized": return "Agent optimized";
    default: return id;
  }
}

function unique(values: Array<string | undefined>): string[] {
  return [...new Set(values.filter((value): value is string => Boolean(value)))].sort();
}

function pickQuery(partial: Partial<AnalyzeQuery>): Partial<AnalyzeQuery> {
  const next: Partial<AnalyzeQuery> = {};
  (Object.keys(DEFAULT_QUERY) as Array<keyof AnalyzeQuery>).forEach((key) => {
    if (partial[key] !== undefined) {
      (next as Record<string, unknown>)[key] = partial[key];
    }
  });
  return next;
}

function downloadJson(name: string, data: unknown) {
  const blob = new Blob([JSON.stringify(data, null, 2)], { type: "application/json" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  link.click();
  URL.revokeObjectURL(url);
}
