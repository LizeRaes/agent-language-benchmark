import { Fragment, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { formatMetric } from "../../comparison";
import { heatFill } from "../../comparison/encoding";
import { heatmapAxisPriority } from "../../comparison/analysisConfig";
import {
  COST, chartAxes, combinations, comparisonHeatmap, comparisonPoints, heatmapVariables, inferVariables, overviewContext, poolVersionLevels, runParameterLabel,
  type OverviewData, type OverviewMetric, type Parameter, type Point
} from "../../comparison/overview";
import { getJson, postJson, statusLabel } from "../../api";
import ExperimentContext from "../../components/ExperimentContext";
import MetricSelect from "../../components/MetricSelect";

export function ConfigurationOverview({ comparisonId, revision, onAdded }: {
  comparisonId: string; revision: number; onAdded: () => void;
}) {
  const [recorded, setData] = useState<OverviewData>();
  const [selected, setSelected] = useState<string[]>([]);
  const [metricId, setMetricId] = useState(COST);
  const [adjustedBars, setAdjustedBars] = useState(true);
  const [adjustedHeatmap, setAdjustedHeatmap] = useState(false);
  const [allCombinations, setAllCombinations] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  useEffect(() => {
    let current = true;
    setError("");
    getJson<OverviewData>(`/api/comparisons/${comparisonId}/overview`).then((next) => {
      if (current) { setData(next); setSelected([]); }
    }).catch((failure) => { if (current) setError(String(failure)); });
    return () => { current = false; };
  }, [comparisonId, revision]);

  async function add() {
    setBusy(true);
    setError("");
    try {
      await postJson(`/api/comparisons/${comparisonId}/runs`, { runIds: selected });
      setSelected([]);
      onAdded();
    } catch (failure) {
      setError(String(failure));
    } finally {
      setBusy(false);
    }
  }

  if (!recorded) return <p className={error ? "notice bad" : "hint"}>{error || "Loading run configurations…"}</p>;
  const { data, summary: pools } = poolVersionLevels(recorded);
  const varyingAxes = chartAxes({ ...data, runs: data.runs.filter((run) => run.included) });
  const chosen = data.analysis?.variables ?? inferVariables(varyingAxes, data.plannedVariables);
  const axes = varyingAxes.filter(({ id }) => chosen.includes(id));
  const heatmapAxes = heatmapVariables(varyingAxes, chosen, heatmapAxisPriority);
  const context = overviewContext(data);
  const explicitVariables = new Set(data.analysis?.variables ?? data.plannedVariables);
  const configurationStart = data.parameters.findIndex(({ id }) => id === "agentSettings");
  const collapsedVaryingLabels = new Set(
    (configurationStart < 0 ? [] : data.parameters.slice(configurationStart))
      .filter(({ id }) => !explicitVariables.has(id))
      .map(({ label }) => label)
  );
  const groups = combinations(data);
  const columns = data.parameters.filter((parameter) => context.varying.some((item) => item.label === parameter.label)
    || context.incomplete.includes(parameter.label));
  const metric = data.metrics.find((metric) => metric.id === metricId) ?? data.metrics[0];
  return <div className="overview-stack configuration-overview">
    {error && <p className="notice bad" role="alert">{error}</p>}
    <section className="card">
      <ExperimentContext context={context} collapsedVaryingLabels={collapsedVaryingLabels} />
      {pools.length > 0 && <details className="configuration-suggestions">
        <summary>Pooled versions ({pools.length})</summary>
        <ul>{pools.map((pool) => <li key={pool.parameter + pool.label}>
          <strong>{pool.parameter} · {pool.label}</strong> · {pool.members.join(", ")}
        </li>)}</ul>
      </details>}
    </section>
    <section className="card">
      <h2>Combinations tested</h2>
      {!groups.length && <p className="hint">No runs are linked to this comparison.</p>}
      {groups.length > 0 && <div className="configuration-table">
        <table>
          <thead><tr>{columns.map(({ id, label }) => <th key={id}>{label}</th>)}<th>Runs</th><th>Included in results</th></tr></thead>
          <tbody>{groups.slice(0, allCombinations ? groups.length : 4).map(({ key, runs }) => <tr key={key}>
            {columns.map((parameter) => <td key={parameter.id}>{runParameterLabel(runs[0], parameter)}</td>)}
            <td><details><summary>n={runs.length}</summary>
              <ul>{runs.map((run) => <li key={run.id}><Link to={"/runs/" + run.id}>{run.label}</Link> · {statusLabel(run.status)}</li>)}</ul>
            </details></td>
            <td>{runs.filter((run) => run.included).length}</td>
          </tr>)}</tbody>
        </table>
      </div>}
      {groups.length > 4 && <button type="button" className="secondary compact configuration-expand"
        aria-expanded={allCombinations} onClick={() => setAllCombinations(!allCombinations)}>
        {allCombinations ? "Show fewer combinations" : `Show ${groups.length - 4} more combinations`}
      </button>}
      {data.candidates.length > 0 && <details className="configuration-suggestions">
        <summary>{data.candidates.length} more matching {data.candidates.length === 1 ? "run" : "runs"}</summary>
        <div className="configuration-suggestion-list">
          {data.candidates.map((run) => <label key={run.id} className="configuration-suggestion">
            <input type="checkbox" checked={selected.includes(run.id)} disabled={busy}
              onChange={() => setSelected((current) => current.includes(run.id) ? current.filter((id) => id !== run.id) : [...current, run.id])} />
            <span><Link to={"/runs/" + run.id}>{run.label}</Link> · {statusLabel(run.status)}
              {columns.length > 0 && <small>{columns.map((parameter) => `${parameter.label}: ${runParameterLabel(run, parameter)}`).join(" · ")}</small>}
            </span>
          </label>)}
        </div>
        <button type="button" disabled={busy || selected.length === 0} onClick={() => void add()}>Add to experiment</button>
      </details>}
    </section>
    <section className="card">
      <div className="configuration-chart-heading">
        <h2>Exploratory results</h2>
        <Link to={`/design?id=${encodeURIComponent(comparisonId)}#analysis-setup`}>Edit analysis setup</Link>
        <label>Output metric<MetricSelect metrics={data.metrics} value={metric.id} onChange={setMetricId} /></label>
        {heatmapAxes.length === 2 && <label>Heatmap values<select value={adjustedHeatmap ? "adjusted" : "raw"}
          onChange={(event) => setAdjustedHeatmap(event.target.value === "adjusted")}>
          <option value="raw">Raw averages</option><option value="adjusted">Change from baseline*</option>
        </select></label>}
        {axes.length > 0 && <label>Bar values<select value={adjustedBars ? "adjusted" : "raw"} onChange={(event) => setAdjustedBars(event.target.value === "adjusted")}>
          <option value="adjusted">Change from baseline*</option><option value="raw">Raw averages</option>
        </select></label>}
      </div>
      {axes.length === 0 && heatmapAxes.length < 2 && <><p className="hint">No variable of interest varies across the included runs.</p>
        <ConfigurationChart key="overall" data={data} axes={[]} controls={[]} metric={metric} adjusted={false} /></>}
      {heatmapAxes.length === 2 && <ConfigurationChart key={heatmapAxes.map(({ id }) => id).join(":")} data={data} axes={heatmapAxes}
        controls={varyingAxes.filter((axis) => !heatmapAxes.includes(axis))} metric={metric} adjusted={adjustedHeatmap} />}
      {axes.map((axis) => <ConfigurationChart key={axis.id} data={data} axes={[axis]}
        controls={varyingAxes.filter(({ id }) => id !== axis.id)} metric={metric} adjusted={adjustedBars} />)}
      {((axes.length > 0 && adjustedBars) || (heatmapAxes.length === 2 && adjustedHeatmap)) && <p className="hint">* Adjusted charts compare against the baseline within matched sets. Each heatmap column uses its own baseline. Each set has equal weight. n is the number of runs contributing to the value.
      </p>}
    </section>
    {data.excludedForTimeout > 0 && <section className="card">
      <h2>Timeouts</h2>
      <p>{data.excludedForTimeout} linked {data.excludedForTimeout === 1 ? "run was" : "runs were"} excluded from results due to a run or batch timeout.</p>
      <p className="hint">We exclude timed-out batches. More detailed timeout handling is coming soon.</p>
    </section>}
  </div>;
}

function ConfigurationChart({ data, axes, controls, metric, adjusted: requestedAdjustment }: {
  data: OverviewData; axes: Parameter[]; controls: Parameter[]; metric: OverviewMetric; adjusted: boolean;
}) {
  const [reference, setReference] = useState(-1);
  const getHeatmap = (adjusted: boolean) => axes.length === 2
    ? comparisonHeatmap(data.runs, axes, metric, adjusted, reference, controls) : undefined;
  const matchedHeatmap = getHeatmap(requestedAdjustment);
  const matched = matchedHeatmap ?? comparisonPoints(data.runs, axes, controls, metric, requestedAdjustment, reference);
  const adjusted = requestedAdjustment && matched.shared > 0;
  const fallback = requestedAdjustment && !adjusted;
  const heatmap = fallback ? getHeatmap(false) : matchedHeatmap;
  const { points, baseline, baselineValue, shared } = heatmap ??
    (fallback ? comparisonPoints(data.runs, axes, controls, metric, false, reference) : matched);
  const heading = axes.map(({ label }) => label).join(" × ");
  const metricLabel = metric.id === COST ? "Cost" : metric.label;
  const baselineLabel = (value: number | null | undefined) => value != null && metric.id === COST
    ? new Intl.NumberFormat("en-US", { style: "currency", currency: "USD", maximumFractionDigits: 6 }).format(value / 100)
    : formatMetric(metric.id, value);
  const name = (point: Point) => point.levels.map(({ label }) => label).join(" · ") || "All included runs";
  const values = points.map(({ value }) => value);
  const scale = Math.max(0, ...values.map((value) => Math.abs(value ?? 0)));
  const format = (point: Point) => {
    if (point.value == null) return "—";
    if (!adjusted) return formatMetric(metric.id, point.value, false, values);
    const suffix = metric.ratioOk ? "%" : ["success_rate", "build.success", "tests.pass_rate"].includes(metric.id) ? " pp" : "";
    const precision = point.value !== 0 && Math.abs(point.value) < .01
      ? { maximumSignificantDigits: 2 } : { maximumFractionDigits: 2 };
    return (point.value > 0 ? "+" : "") + point.value.toLocaleString(undefined, precision) + suffix;
  };
  const n = (point: Point) => `n=${point.n}${point.n !== point.measured ? ` of ${point.measured} measured` : ""}`;
  const columns = axes.length === 2 ? [...new Set(points.map((point) => point.levels[1].key))] : [];
  const rows = axes.length === 2 ? [...new Set(points.map((point) => point.levels[0].key))] : [];
  const aggregate = adjusted && heatmap?.aggregate.some((point) => point.value != null) ? heatmap.aggregate : undefined;
  function cell(point: Point, key: string) {
    const color = heatFill(values, point.value, metric.higherBetter, adjusted ? undefined : metric.id);
    return <div key={key} className={`al-cell ${point.value == null ? "missing" : color ? "heat" : "none"}`}
      style={color ? { background: color, color: "#0b1410" } : undefined}>
      {format(point)}<small>{n(point)}</small>
    </div>;
  }
  return <section className="configuration-chart">
    <div className="configuration-chart-heading">
      <h3>{heading ? `${metricLabel} by ${heading}` : metricLabel}</h3>
      {requestedAdjustment && baseline >= 0 && <label>Baseline<select value={baseline} onChange={(event) => setReference(Number(event.target.value))}>
        {heatmap ? heatmap.references.map((label, index) => <option key={index} value={index}>{label}</option>) :
          points.map((point, index) => point.measured > 0 && <option key={index} value={index}>{name(point)}</option>)}
      </select></label>}
    </div>
    {fallback && <p className="hint">Showing raw averages because the available measurements could not be matched to the selected baseline.</p>}
    {adjusted && <p className="hint">{heatmap ? `${shared} of ${columns.length} columns have matched measurements` :
      `${shared} matched ${shared === 1 ? "set" : "sets"}`}</p>}
    {!heatmap && requestedAdjustment && baseline >= 0 && baselineValue != null &&
      <p className="configuration-baseline"><strong>{adjusted ? "Center line" : "Baseline average"} · {name(points[baseline])}</strong>
        {" · "}{baselineLabel(baselineValue)}</p>}
    {axes.length === 2 ? <div className="configuration-table">
      <div className="al-matrix heat" style={{ gridTemplateColumns: `minmax(90px, auto) repeat(${Math.max(1, columns.length + Number(!!aggregate))}, minmax(100px, 1fr))` }}>
        <div />
        {columns.map((column) => <div key={column} className="al-head">
          {points.find((point) => point.levels[1].key === column)?.levels[1].label}
          {adjusted && <small className="configuration-column-baseline">Baseline {baselineLabel(
            heatmap?.columnBaselines.find((item) => item.column === column)?.value)}</small>}
        </div>)}
        {aggregate && <div className="al-head">Across matched columns*</div>}
        {rows.map((row, index) => (
          <Fragment key={row}>
            <div className="al-head row-lab">{points.find((point) => point.levels[0].key === row)?.levels[0].label}</div>
            {points.filter((point) => point.levels[0].key === row).map((point) => cell(point, point.levels[1].key))}
            {aggregate && cell(aggregate[index], "aggregate")}
          </Fragment>
        ))}
      </div>
    </div> : <div className="configuration-bars" aria-label={heading || "Overall result"}>
      {points.map((point) => {
        const size = point.value == null || scale === 0 ? 0 : 100 * Math.abs(point.value) / scale;
        const width = adjusted ? size / 2 : size;
        return <div className="configuration-bar-row" key={point.levels[0]?.key ?? "overall"}>
          <span>{name(point)}</span>
          <div className={`configuration-bar-track ${adjusted ? "relative" : ""}`} aria-hidden="true">
            {point.value === 0 ? <i className="configuration-zero" style={{ left: adjusted ? "50%" : "0%" }} />
              : point.value != null && <i style={{ width: `${width}%`,
                left: `${adjusted ? point.value < 0 ? 50 - width : 50 : 0}%` }} />}
          </div>
          <span><strong>{format(point)}</strong> <small>{n(point)}</small></span>
        </div>;
      })}
    </div>}
  </section>;
}
