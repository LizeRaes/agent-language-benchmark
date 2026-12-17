import { Fragment, useState } from "react";
import {
  axisName,
  formatMetric,
  formatTokenCount,
  formatUsd,
  type AnalyzeReport,
  type GroupResult
} from "../../comparison";
import {
  HEAT_STOPS,
  heatFill,
  heatGradientCss,
  heatTickValues,
  magnitude,
  metricHigherBetter,
  toneFor
} from "../../comparison/encoding";
import { derivedFindings, inclusionCaption, valueOf } from "../../comparison/findings";
import { metricOptions } from "../../comparison/metricOptions";
import { languageName, shortAgent } from "../../tags";

const HEAT_METRICS = [
  "agent.wall_clock_ms",
  "cost.list_price_cents",
  "code.lines_changed",
  "agent.turns",
  "agent.tool_calls",
  "tokens.total",
  "skill.observed_accesses",
  "success_rate"
];

const TABLE_METRICS = [
  "success_rate",
  "agent.wall_clock_ms",
  "cost.list_price_cents",
  "code.lines_changed",
  "tokens.total",
  "skill.observed_accesses",
  "cost.provider_reported_usd",
  "cost_per_success",
  "runtime.harness_wall_ms",
  "runtime.harness_peak_rss_bytes",
  "runtime.p50_ms",
  "runtime.p95_ms",
  "runtime.p99_ms",
  "runtime.throughput_ops"
];

export function OverviewPanel({
  report,
  focusMetric,
  setFocusMetric,
  valueMode,
  setValueMode,
  onInspect,
  onExplore,
  onSubcompare
}: {
  report: AnalyzeReport;
  focusMetric: string;
  setFocusMetric: (id: string) => void;
  valueMode: "adjusted" | "raw";
  setValueMode: (mode: "adjusted" | "raw") => void;
  onInspect: (agent: string, language: string) => void;
  onExplore: (agent: string, language: string) => void;
  onSubcompare: (agent: string, language: string) => void;
}) {
  const [drawer, setDrawer] = useState<{ agent: string; language: string } | null>(null);
  const [sortKey, setSortKey] = useState("success_rate");
  const [expanded, setExpanded] = useState<string | null>(null);
  const [tokenScale, setTokenScale] = useState<"independent" | "shared">("independent");
  const tokenHeat = focusMetric.includes("tokens");
  const costHeat = focusMetric.includes("cost");
  const findings = derivedFindings(report);
  const agents = unique(report.interaction.map((point) => point.agent));
  const languages = unique(report.interaction.map((point) => point.language));
  const groups = sortedGroups(report.groups, sortKey, valueMode, report.metrics.find((item) => item.id === sortKey)?.higherBetter ?? false);
  const tableColumns = report.metrics.filter((metric) => (TABLE_METRICS.includes(metric.id) || metric.id === focusMetric) && metric.id !== "success_rate");
  const anyLow = groups.some((group) => group.lowEvidence);
  const heatMetric = report.metrics.find((item) => item.id === focusMetric);
  const heatHigher = metricHigherBetter(focusMetric, heatMetric?.higherBetter);
  const heatOptions = heatMetricIds(report, focusMetric);
  const heatValues = report.interaction
    .filter((point) => heatEligible(report, point, valueMode))
    .map((point) => valueOf(point, focusMetric, valueMode));

  function pointFor(agent: string, language: string) {
    return report.interaction.find((item) => item.agent === agent && item.language === language);
  }

  return (
    <div className="overview-stack">
      <section>
        <div className="section-head tight">
          <h2>Agent × Language</h2>
        </div>
        <div className="metric-radios">
          {heatOptions.map(({ id, label, highlighted }) => (
            <label key={id} className={focusMetric === id ? "on" : ""}>
              <input type="radio" name="heat-metric" checked={focusMetric === id} onChange={() => setFocusMetric(id)} />
              {highlighted ? <strong>{label}</strong> : label}
            </label>
          ))}
        </div>
        <div className="al-matrix heat" style={{ gridTemplateColumns: `120px repeat(${Math.max(1, languages.length)}, minmax(${tokenHeat ? 176 : 120}px, 1fr))` }}>
          <div />
          {languages.map((language) => <div key={language} className="al-head">{languageName(language)}</div>)}
          {agents.map((agent) => (
            <Fragment key={agent}>
              <div className="al-head row-lab">{shortAgent(agent)}</div>
              {languages.map((language) => {
                const point = pointFor(agent, language);
                const matched = matchedCell(report, point);
                if (tokenHeat) {
                  return (
                    <TokenHeatCell
                      key={`${agent}-${language}`}
                      report={report}
                      point={point}
                      matched={matched}
                      valueMode={valueMode}
                      scale={tokenScale}
                      onOpen={() => point && setDrawer({ agent: point.agent, language: point.language })}
                    />
                  );
                }
                const value = point ? valueOf(point, focusMetric, valueMode) : null;
                const missing = !point || point.missing || value == null;
                const colorize = heatEligible(report, point, valueMode);
                const tone = !point || point.missing
                  ? "missing"
                  : (!colorize ? "none" : "heat");
                const fill = tone === "heat" ? heatFill(heatValues, value, heatHigher, focusMetric) : undefined;
                return (
                  <button
                    key={`${agent}-${language}`}
                    className={`al-cell ${tone} ${costHeat ? "cost-heat" : ""}`}
                    style={fill ? { background: fill, color: "#0b1410" } : undefined}
                    onClick={() => point && setDrawer({ agent: point.agent, language: point.language })}
                  >
                    {missing ? "—" : formatMetric(focusMetric, value, false, heatValues)}
                    <small>{heatCaption(point, focusMetric, matched)}</small>
                    {costHeat && point && !point.missing ? (
                      <span className="heat-tip cost-tip">{costTooltip(point, valueMode)}</span>
                    ) : null}
                  </button>
                );
              })}
            </Fragment>
          ))}
        </div>
        <div className="legend-row heat-legend">
          {tokenHeat ? (
            <>
              <div className="cat-legend">
                {TOKEN_CATS.map((cat) => (
                  <span key={cat.key} className="cat-item">
                    <i className={`cat-swatch ${cat.key}`} />
                    {cat.label}
                  </span>
                ))}
              </div>
              {tokenScale === "shared" ? (
                <HeatScale
                  values={sharedTokenValues(report, valueMode)}
                  metricId="tokens.viz.input"
                  higherBetter={false}
                  label="Shared intensity"
                />
              ) : (
                <div className="heat-scale">
                  <div className="heat-scale-label">Intensity (independent per category)</div>
                  <div className="heat-scale-bar" style={{ background: heatGradientCss() }} />
                  <div className="heat-scale-ticks">
                    <span>Low</span>
                    <span>High</span>
                  </div>
                </div>
              )}
              <label className="scale-toggle">
                <input
                  type="checkbox"
                  checked={tokenScale === "shared"}
                  onChange={(e) => setTokenScale(e.target.checked ? "shared" : "independent")}
                />
                Shared scale
              </label>
            </>
          ) : (
            <HeatScale values={heatValues} metricId={focusMetric} higherBetter={heatHigher} />
          )}
          <span className="swatch missing" /> Unavailable
          <span className="legend-foot">{coverageFoot(report)}</span>
        </div>
      </section>

      <details className="method-details">
        <summary>Dataset and comparison details</summary>
        <div className="section-head tight" style={{ marginTop: 12 }}>
          <h2>Adjusted overall results</h2>
          <select value={valueMode} onChange={(e) => setValueMode(e.target.value as "adjusted" | "raw")}>
            <option value="adjusted">Adjusted</option>
            <option value="raw">Raw pooled</option>
          </select>
        </div>
        {anyLow && <p className="caption warn">Low evidence for this comparison — few matched tasks. Treat rankings as descriptive.</p>}
        <div className="table-wrap">
          <table className="results-table dense">
            <thead>
              <tr>
                <th>Group</th>
                <th>Success</th>
                {tableColumns.map((metric) => (
                  <th key={metric.id}>
                    <button className="th-sort" onClick={() => setSortKey(metric.id)}>{axisName(metric.id, metric.label)}{sortKey === metric.id ? " ▾" : ""}</button>
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {groups.map((group) => (
                <Fragment key={group.key}>
                  <tr onClick={() => setExpanded(expanded === group.key ? null : group.key)}>
                    <td>{group.label}</td>
                    <td>{successCell(group, valueMode)}<small>{group.matchedTasks} matched tasks · {group.eligibleRuns} in estimate</small></td>
                    {tableColumns.map((metric) => {
                      const estimate = group.metrics[metric.id];
                      const value = valueMode === "raw" ? estimate?.rawMean : (estimate?.adjustedAvailable ? estimate.adjustedMean : null);
                      const peers = groups.map((item) => {
                        const peer = item.metrics[metric.id];
                        return valueMode === "raw" ? peer?.rawMean : (peer?.adjustedAvailable ? peer.adjustedMean : null);
                      });
                      const tone = toneFor(peers, value, metric.higherBetter, metric.id);
                      const mag = magnitude(peers, value);
                      return (
                        <td key={metric.id} className={`tone-${tone}`}>
                          <div className="cell-val">
                            {cell(estimate, metric.id, valueMode, peers)}
                            {value != null && <i className="mag" style={{ width: `${Math.max(8, mag * 100)}%` }} />}
                          </div>
                          {estimate?.includedAdjusted != null ? <small>n={estimate.includedAdjusted}</small> : null}
                        </td>
                      );
                    })}
                  </tr>
                  {expanded === group.key && (
                    <tr className="expand-row">
                      <td colSpan={2 + tableColumns.length}>
                        <StratumDetail group={group} focusMetric={focusMetric} />
                      </td>
                    </tr>
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        </div>
        {findings.length > 0 && (
          <>
            <h2>Observations</h2>
            <ul className="findings">
              {findings.map((item) => <li key={item}>{item}</li>)}
            </ul>
          </>
        )}
        <p className="caption">{report.weightingNote} Method {report.methodVersion}. {inclusionCaption(report)}</p>
      </details>

      {drawer && (
        <CellDrawer
          report={report}
          point={report.interaction.find((item) => item.agent === drawer.agent && item.language === drawer.language)}
          valueMode={valueMode}
          onClose={() => setDrawer(null)}
          onInspect={() => { onInspect(drawer.agent, drawer.language); setDrawer(null); }}
          onExplore={() => { onExplore(drawer.agent, drawer.language); setDrawer(null); }}
          onSubcompare={() => { onSubcompare(drawer.agent, drawer.language); setDrawer(null); }}
        />
      )}
    </div>
  );
}

function CellDrawer({
  report,
  point,
  valueMode,
  onClose,
  onInspect,
  onExplore,
  onSubcompare
}: {
  report: AnalyzeReport;
  point?: AnalyzeReport["interaction"][number];
  valueMode: "adjusted" | "raw";
  onClose: () => void;
  onInspect: () => void;
  onExplore: () => void;
  onSubcompare: () => void;
}) {
  if (!point) return null;
  const combo = report.combinations.filter((row) => row.agent === point.agent && row.language === point.language);
  return (
    <div className="drawer-backdrop" onClick={onClose}>
      <aside className="drawer" onClick={(e) => e.stopPropagation()}>
        <div className="section-head tight">
          <h2>{shortAgent(point.agent)} × {languageName(point.language)}</h2>
          <button className="secondary" onClick={onClose}>Close</button>
        </div>
        <p className="caption">
          {point.missing ? "No runs for this combination." : `${point.successes ?? 0}/${point.runs ?? 0} passed · ${point.matchedTasks} matched tasks · ${point.includedAdjusted ?? 0} in adjusted set · ${point.eligibleRuns ?? 0} eligible`}
        </p>
        {!point.missing && (
          <table className="results-table dense">
            <thead><tr><th>Metric</th><th>Adjusted</th><th>Raw</th></tr></thead>
            <tbody>
              {Object.keys({ ...point.adjusted, ...point.raw }).map((id) => (
                <tr key={id}>
                  <td>{axisName(id)}</td>
                  <td>{formatMetric(id, point.adjusted[id], false, report.interaction.map((item) => item.adjusted[id]))}</td>
                  <td>{formatMetric(id, point.raw?.[id], false, report.interaction.map((item) => item.raw?.[id]))}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
        {combo.length > 0 && (
          <p className="caption" style={{ marginTop: 12 }}>
            {combo.map((row) => `${row.category}: ${row.successes}/${row.runs} passed, ${row.includedAdjusted} matched`).join(" · ")}
          </p>
        )}
        <div className="row" style={{ marginTop: 16 }}>
          <button onClick={onInspect}>Inspect runs</button>
          <button className="secondary" onClick={onExplore}>Explore</button>
          <button className="secondary" onClick={onSubcompare}>Save subcomparison</button>
        </div>
      </aside>
    </div>
  );
}

function StratumDetail({ group, focusMetric }: { group: GroupResult; focusMetric: string }) {
  const estimate = group.metrics[focusMetric];
  if (!estimate) return <p className="caption">No estimate for this metric.</p>;
  const stratumPeers = (estimate.strata ?? []).map((stratum) => stratum.mean);
  return (
    <div>
      <p className="caption">
        {estimate.note || "Stratum-level means. Weights are identical across groups."}
        {estimate.adjustedMedian != null ? ` Reweighted empirical median: ${formatMetric(focusMetric, estimate.adjustedMedian, false, stratumPeers)}.` : ""}
        {estimate.ciLow != null ? ` 95% interval: ${formatMetric(focusMetric, estimate.ciLow, false, stratumPeers)} – ${formatMetric(focusMetric, estimate.ciHigh, false, stratumPeers)}.` : ""}
      </p>
      <table>
        <thead><tr><th>Stratum</th><th>n</th><th>Mean</th><th>Weight</th></tr></thead>
        <tbody>
          {(estimate.strata ?? []).map((stratum) => (
            <tr key={stratum.key}>
              <td>{stratum.key}</td>
              <td>{stratum.n}</td>
              <td>{formatMetric(focusMetric, stratum.mean, false, stratumPeers)}</td>
              <td>{stratum.weight == null ? "—" : `${(stratum.weight * 100).toFixed(1)}%`}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

const TOKEN_CATS = [
  { id: "tokens.viz.input", key: "input", label: "Input", strip: "#3d9cf0" },
  { id: "tokens.viz.cache", key: "cache", label: "Cache", strip: "#a78bfa" },
  { id: "tokens.viz.output", key: "output", label: "Output", strip: "#e0b14b" }
] as const;

type InteractionPoint = AnalyzeReport["interaction"][number];

function TokenHeatCell({
  report,
  point,
  matched,
  valueMode,
  scale,
  onOpen
}: {
  report: AnalyzeReport;
  point?: InteractionPoint;
  matched: boolean;
  valueMode: "adjusted" | "raw";
  scale: "independent" | "shared";
  onOpen: () => void;
}) {
  if (!point || point.missing) {
    return (
      <button className="al-cell missing token-heat" onClick={onOpen}>
        —<small>No runs</small>
      </button>
    );
  }
  const segments = TOKEN_CATS.map((cat) => {
    const value = valueOf(point, cat.id, valueMode);
    return { ...cat, value };
  });
  const present = segments.filter((seg) => seg.value != null && seg.value > 0);
  const total = present.reduce((sum, seg) => sum + (seg.value ?? 0), 0);
  const colorize = heatEligible(report, point, valueMode);
  const shared = scale === "shared" ? sharedTokenValues(report, valueMode) : null;
  const missing = present.length === 0;
  return (
    <button className={`al-cell token-heat ${colorize ? "heat" : "none"}`} onClick={onOpen}>
      <div className="token-segs">
        {(missing ? TOKEN_CATS.map((cat) => ({ ...cat, value: null as number | null })) : segments).map((seg) => {
          const value = seg.value;
          const width = missing || total <= 0 ? 1 / 3 : value == null || value <= 0 ? 0 : value / total;
          if (width <= 0) return null;
          const peers = shared ?? tokenCategoryValues(report, seg.id, valueMode);
          const fill = colorize && value != null ? heatFill(peers, value, false, seg.id) : "#1b232c";
          return (
            <span
              key={seg.key}
              className={`token-seg ${seg.key}${width < 0.14 ? " slim" : ""}`}
              style={{ flexGrow: width, flexBasis: 0, background: fill, color: "#0b1410" }}
              title={`${seg.label}: ${value == null ? "not reported" : Math.round(value).toLocaleString()}`}
            >
              {value != null ? <span className="token-count">{formatTokenCount(value, peers)}</span> : null}
            </span>
          );
        })}
      </div>
      <div className="token-strip">
        {(missing ? TOKEN_CATS.map((cat) => ({ ...cat, value: 1 })) : segments).map((seg) => {
          const value = seg.value ?? 0;
          const width = total <= 0 ? 1 / 3 : value <= 0 ? 0 : value / total;
          if (width <= 0) return null;
          return <i key={seg.key} style={{ flexGrow: width, flexBasis: 0, background: seg.strip }} />;
        })}
      </div>
      <small>{matched ? `n=${point.runs ?? 0}` : `n=${point.runs ?? 0} · unmatched`}</small>
      <span className="heat-tip">{tokenTooltip(point, valueMode, segments, total)}</span>
    </button>
  );
}

function tokenCategoryValues(report: AnalyzeReport, metricId: string, mode: "adjusted" | "raw"): Array<number | null> {
  return report.interaction
    .filter((point) => heatEligible(report, point, mode))
    .map((point) => valueOf(point, metricId, mode));
}

function sharedTokenValues(report: AnalyzeReport, mode: "adjusted" | "raw"): Array<number | null> {
  return TOKEN_CATS.flatMap((cat) => tokenCategoryValues(report, cat.id, mode));
}

function tokenTooltip(
  point: InteractionPoint,
  mode: "adjusted" | "raw",
  segments: Array<{ id: string; key: string; label: string; value: number | null }>,
  total: number
): string {
  const src = mode === "raw" ? point.raw : point.adjusted;
  const lines = [
    `${point.runs ?? 0} run${(point.runs ?? 0) === 1 ? "" : "s"} in this cell`,
    ...segments.map((seg) => {
      if (seg.value == null) {
        return `${seg.label}: not reported`;
      }
      const pct = total > 0 ? `${((seg.value / total) * 100).toFixed(1)}%` : "—";
      return `${seg.label}: ${Math.round(seg.value).toLocaleString()} (${pct})`;
    })
  ];
  const detail = [
    ["Uncached input", src?.["tokens.uncached_input"]],
    ["Cache writes", src?.["tokens.cache_creation"]],
    ["Cache reads", src?.["tokens.cache_read"]],
    ["Output", src?.["tokens.output"]],
    ["Reasoning", src?.["tokens.reasoning"]],
    ["Unclassified", src?.["tokens.unclassified"]],
    ["Provider total", src?.["tokens.reported_total"]]
  ] as const;
  for (const [label, value] of detail) {
    if (value != null) {
      lines.push(`${label}: ${Math.round(value).toLocaleString()}`);
    }
  }
  if (src?.["tokens.unclassified"] != null) {
    lines.push("Unclassified residual is not treated as reasoning.");
  }
  if (src?.["tokens.cache_read"] == null && src?.["tokens.viz.cache"] == null) {
    lines.push("Cache-read telemetry was not reported for this cell — not assumed to be zero.");
  }
  return lines.join("\n");
}

function costTooltip(point: InteractionPoint, mode: "adjusted" | "raw"): string {
  const src = mode === "raw" ? point.raw : point.adjusted;
  const usd = (cents?: number) => cents == null ? "—" : formatUsd(cents / 100);
  const lines = [
    `API-equivalent: ${src?.["cost.api_equivalent_usd"] != null ? formatUsd(src["cost.api_equivalent_usd"]) : usd(src?.["cost.list_price_cents"])}`,
    `Provider-reported: ${src?.["cost.provider_reported_usd"] != null ? formatUsd(src["cost.provider_reported_usd"]) : "not reported"}`,
    "Subscription expenditure: not billed per run"
  ];
  if (src?.["cost.list_price_cents"] == null && src?.["cost.api_equivalent_usd"] == null) {
    lines.push("No list price: unknown model id, or the CLI reported no input/output tokens.");
  }
  const parts = [
    ["Uncached input", src?.["cost.uncached_input_cents"]],
    ["Cache writes", src?.["cost.cache_creation_cents"]],
    ["Cache reads", src?.["cost.cache_read_cents"]],
    ["Output", src?.["cost.output_cents"]],
    ["Reasoning", src?.["cost.reasoning_cents"]]
  ] as const;
  for (const [label, cents] of parts) {
    if (cents != null) {
      lines.push(`${label}: ${usd(cents)}`);
    }
  }
  return lines.join("\n");
}

function HeatScale({
  values,
  metricId,
  higherBetter,
  label
}: {
  values: Array<number | null | undefined>;
  metricId: string;
  higherBetter: boolean;
  label?: string;
}) {
  const ticks = heatTickValues(values, higherBetter, metricId);
  const format = (value: number) => formatMetric(metricId, value, false, values);
  if (!ticks) return null;
  if (ticks.length === 1) {
    return (
      <div className="heat-scale">
        {label ? <div className="heat-scale-label">{label}</div> : null}
        <div className="heat-scale-bar" style={{ background: `rgb(${HEAT_STOPS[0].join(",")})` }} />
        <div className="heat-scale-ticks">
          <span>{format(ticks[0])}</span>
        </div>
      </div>
    );
  }
  return (
    <div className="heat-scale">
      {label ? <div className="heat-scale-label">{label}</div> : null}
      <div className="heat-scale-bar" style={{ background: heatGradientCss() }} />
      <div className="heat-scale-ticks">
        {ticks.map((tick, index) => (
          <span key={index}>{format(tick)}</span>
        ))}
      </div>
    </div>
  );
}

function successCell(group: GroupResult, mode: string): string {
  const success = group.metrics.success_rate;
  const n = (mode === "raw" ? success?.rawN : success?.includedAdjusted) ?? success?.rawN ?? group.eligibleRuns;
  const rate = mode === "raw" ? success?.rawMean : (success?.adjustedAvailable ? success?.adjustedMean : success?.rawMean);
  if (rate == null || n == null) return `${group.eligibleRuns}`;
  return `${Math.round(rate * 100)}% · ${Math.round(rate * n)}/${n}`;
}

function cell(
  estimate: GroupResult["metrics"][string] | undefined,
  id: string,
  mode: string,
  peers?: Array<number | null | undefined>
): string {
  if (!estimate) return "—";
  if (estimate.unbounded) return "unbounded";
  if (mode === "raw") return formatMetric(id, estimate.rawMean, false, peers);
  if (!estimate.adjustedAvailable) return "—";
  return formatMetric(id, estimate.adjustedMean, false, peers);
}

function sortedGroups(groups: GroupResult[], sortKey: string, mode: string, higherBetter: boolean): GroupResult[] {
  return [...groups].sort((a, b) => {
    const av = numeric(a.metrics[sortKey], mode);
    const bv = numeric(b.metrics[sortKey], mode);
    if (av == null && bv == null) return a.key.localeCompare(b.key);
    if (av == null) return 1;
    if (bv == null) return -1;
    return higherBetter ? bv - av : av - bv;
  });
}

function numeric(estimate: GroupResult["metrics"][string] | undefined, mode: string): number | null {
  if (!estimate) return null;
  if (mode === "raw") return estimate.rawMean ?? null;
  return estimate.adjustedAvailable ? estimate.adjustedMean ?? null : null;
}

function unique(values: string[]): string[] {
  return [...new Set(values)].sort();
}

function matchedCell(report: AnalyzeReport, point?: AnalyzeReport["interaction"][number]): boolean {
  if (!point || point.missing) return false;
  const heat = report.heatmap.find((cell) => cell.agent === point.agent && cell.language === point.language);
  if (heat?.includedAdjusted != null) return heat.includedAdjusted > 0;
  return (point.includedAdjusted ?? 0) > 0;
}

function heatEligible(report: AnalyzeReport, point: InteractionPoint | undefined, mode: "adjusted" | "raw"): boolean {
  if (!point || point.missing) return false;
  if (mode === "raw") return true;
  return matchedCell(report, point);
}

function heatLabel(id: string, report?: AnalyzeReport): string {
  if (id === "tokens.total") return "Tokens";
  if (id === "agent.wall_clock_ms") return "Dev. time";
  if (id === "cost.list_price_cents") return "Cost";
  if (id === "code.lines_changed") return "Lines changed";
  if (id === "success_rate") return "Success";
  const catalog = report?.metrics.find((item) => item.id === id)?.label;
  if (catalog) return catalog;
  return id.replace("runtime.", "").replaceAll("_", " ");
}

function heatMetricIds(report: AnalyzeReport, focusMetric: string) {
  const ids = [...HEAT_METRICS];
  const present = new Set<string>();
  for (const point of report.interaction) {
    for (const key of Object.keys(point.raw ?? {})) {
      if ((key.startsWith("runtime.") || key.startsWith("track.")) && (point.raw?.[key] != null || point.adjusted?.[key] != null)) {
        present.add(key);
      }
    }
  }
  for (const metric of report.metrics) {
    if (metric.family === "performance" && present.has(metric.id) && !ids.includes(metric.id)) {
      ids.push(metric.id);
    }
  }
  if (focusMetric && !ids.includes(focusMetric) && (focusMetric.startsWith("runtime.") || focusMetric.startsWith("track.") || report.metrics.some((item) => item.id === focusMetric))) {
    ids.push(focusMetric);
  }
  return metricOptions(ids.map((id) => ({ id, label: heatLabel(id, report) })), present);
}

function heatCaption(point: InteractionPoint | undefined, metric: string, matched: boolean): string {
  if (!point || point.missing) return "No runs";
  const n = point.nByMetric?.[metric] ?? (point.raw?.[metric] != null || point.adjusted?.[metric] != null ? point.runs : 0);
  const label = `n=${n ?? 0}`;
  return matched ? label : `${label} · unmatched`;
}

function coverageFoot(report: AnalyzeReport): string {
  const s = report.support;
  return `${s.includedAdjusted}/${s.eligibleRuns} matched · ${s.sharedStrata}/${s.totalStrata} strata`;
}
