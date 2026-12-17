import { Fragment, useMemo, useState } from "react";
import { Bar, BarChart, CartesianGrid, Cell, ComposedChart, LabelList, Legend, Line, LineChart, ReferenceLine, ResponsiveContainer, Scatter, Tooltip, XAxis, YAxis } from "recharts";
import { axisName, formatMetric, type AnalyzeReport, type GroupResult } from "../../comparison";
import { valueOf } from "../../comparison/findings";
import MetricSelect from "../../components/MetricSelect";
import { explorerRelativeBars, formatSignedPct, percentDomain, type RelativeBar } from "../../comparison/relative";
import { shortAgent, shortLanguage } from "../../tags";

const AGENT_COLORS: Record<string, string> = {
  "claude-code": "#f3b27a",
  codex: "#7ee7d6",
  cursor: "#f9a8d4",
  gemini: "#f5d76e"
};

type ChartType = "bar" | "heatmap" | "interaction" | "pareto" | "rawadj";

export function ExplorePanel({
  report,
  groups,
  focusMetric,
  setFocusMetric,
  valueMode
}: {
  report: AnalyzeReport;
  groups: GroupResult[];
  focusMetric: string;
  setFocusMetric: (id: string) => void;
  valueMode: "adjusted" | "raw";
}) {
  const [chart, setChart] = useState<ChartType>("bar");
  const [scale, setScale] = useState<"linear" | "log">(focusMetric.includes("tokens") || focusMetric.includes("runtime") ? "log" : "linear");
  const meta = report.metrics.find((item) => item.id === focusMetric);
  const measuredPerformance = new Set(report.metrics.filter(({ family, id }) =>
    family === "performance" && groups.some((group) => (group.metrics[id]?.rawN ?? 0) > 0)).map(({ id }) => id));
  const metricPeers = report.interaction.map((point) => valueOf(point, focusMetric, valueMode));
  const axisPeers = scale === "log" ? undefined : metricPeers;
  const formatFocus = (value: number | string) => formatMetric(focusMetric, Number(value), false, axisPeers);
  const allPassed = report.dataset.selectedRuns > 0 && report.dataset.successfulRuns === report.dataset.selectedRuns;
  const hideSuccessChart = focusMetric === "success_rate" && allPassed && chart === "bar";

  const barData = groups.map((group) => {
    const estimate = group.metrics[focusMetric];
    return {
      key: group.label,
      value: valueMode === "raw" ? estimate?.rawMean : (estimate?.adjustedAvailable ? estimate.adjustedMean : null),
      raw: estimate?.rawMean ?? null,
      adjusted: estimate?.adjustedAvailable ? estimate.adjustedMean : null
    };
  });
  const relativeBars = useMemo(
    () => explorerRelativeBars(report, groups, focusMetric, valueMode),
    [report, groups, focusMetric, valueMode]
  );
  const relativeDomain = percentDomain(relativeBars.map((bar) => bar.pct));

  const languages = unique(report.interaction.map((point) => point.language));
  const agents = unique(report.interaction.map((point) => point.agent));
  const lineData = languages.map((language) => {
    const row: Record<string, string | number | null> = { language: shortLanguage(language) };
    for (const agent of agents) {
      const point = report.interaction.find((item) => item.agent === agent && item.language === language);
      row[agent] = point ? valueOf(point, focusMetric, valueMode) : null;
    }
    return row;
  });

  const scatter = useMemo(() => (report.pareto?.points || [])
    .filter((point) => !point.missing && point.x != null && point.y != null)
    .map((point) => ({ ...point, label: `${shortLanguage(point.language)} / ${shortAgent(point.agent)}` })), [report.pareto]);
  const frontier = [...scatter.filter((point) => point.onFrontier)].sort((a, b) => (a.x ?? 0) - (b.x ?? 0));

  return (
    <section>
      <div className="section-head tight">
        <h2>Metric explorer</h2>
        <div className="row">
          <MetricSelect metrics={report.metrics} value={focusMetric} onChange={setFocusMetric} measuredPerformance={measuredPerformance} />
          <select value={chart} onChange={(e) => setChart(e.target.value as ChartType)}>
            <option value="bar">Grouped bar</option>
            <option value="heatmap">Heatmap</option>
            <option value="interaction">Interaction</option>
            <option value="pareto">Pareto</option>
            <option value="rawadj">Raw vs adjusted</option>
          </select>
          <select value={scale} onChange={(e) => setScale(e.target.value as "linear" | "log")}>
            <option value="linear">Linear</option>
            <option value="log">Log</option>
          </select>
        </div>
      </div>
      {hideSuccessChart ? (
        <p className="caption">All {report.dataset.selectedRuns} runs passed.</p>
      ) : chart === "heatmap" ? (
        <HeatMini report={report} metric={focusMetric} mode={valueMode} />
      ) : chart === "interaction" ? (
        <div className="chart-with-axes">
          <div className="axis-y-name">{axisName(focusMetric, meta?.label)}</div>
          <div className="chart-body">
            <ResponsiveContainer width="100%" height={360}>
              <LineChart data={lineData} margin={{ top: 8, right: 16, left: 8, bottom: 8 }}>
                <CartesianGrid stroke="#2a3542" />
                <XAxis dataKey="language" stroke="#93a4b5" />
                <YAxis stroke="#93a4b5" width={88} scale={scale} domain={scale === "log" ? [1, "auto"] : ["auto", "auto"]} tickFormatter={formatFocus} />
                <Tooltip formatter={(value) => formatFocus(Number(value))} />
                <Legend />
                {agents.map((agent) => (
                  <Line key={agent} type="monotone" dataKey={agent} name={shortAgent(agent)} stroke={AGENT_COLORS[agent] || "#3d9cf0"} connectNulls={false} dot />
                ))}
              </LineChart>
            </ResponsiveContainer>
            <div className="axis-x-name">Language</div>
          </div>
        </div>
      ) : chart === "pareto" ? (
        <div className="chart-with-axes">
          <div className="axis-y-name">{report.pareto.yMetric.includes("wall_clock") ? axisName(report.pareto.yMetric) : report.pareto.yLabel}</div>
          <div className="chart-body">
            <ResponsiveContainer width="100%" height={360}>
              <ComposedChart margin={{ top: 16, right: 16, left: 8, bottom: 8 }}>
                <CartesianGrid stroke="#2a3542" />
                <XAxis type="number" dataKey="x" stroke="#93a4b5" scale={scale} domain={scale === "log" ? [1, "auto"] : ["auto", "auto"]} tickFormatter={(value) => formatMetric(report.pareto.xMetric, Number(value), false, scale === "log" ? undefined : scatter.map((point) => point.x))} />
                <YAxis type="number" dataKey="y" stroke="#93a4b5" width={88} tickFormatter={(value) => formatMetric(report.pareto.yMetric, Number(value), false, scatter.map((point) => point.y))} />
                <Tooltip labelFormatter={(_, payload) => payload?.[0]?.payload?.label || ""} />
                <Legend />
                {agents.map((agent) => (
                  <Scatter key={agent} name={shortAgent(agent)} data={scatter.filter((point) => point.agent === agent)} fill={AGENT_COLORS[agent] || "#3d9cf0"} />
                ))}
                <Line type="linear" data={frontier} dataKey="y" name="Pareto frontier" stroke="#9fe0c3" strokeDasharray="6 4" dot={false} legendType="line" />
              </ComposedChart>
            </ResponsiveContainer>
            <div className="axis-x-name">{report.pareto.xLabel}</div>
          </div>
        </div>
      ) : chart === "rawadj" ? (
        <div className="chart-with-axes">
          <div className="axis-y-name">{report.compareLabel}</div>
          <div className="chart-body">
            <ResponsiveContainer width="100%" height={360}>
              <BarChart data={barData} layout="vertical" margin={{ top: 8, right: 24, left: 8, bottom: 8 }}>
                <CartesianGrid stroke="#2a3542" />
                <XAxis type="number" stroke="#93a4b5" scale={scale} domain={scale === "log" ? [1, "auto"] : ["auto", "auto"]} tickFormatter={formatFocus} />
                <YAxis type="category" dataKey="key" stroke="#93a4b5" width={110} />
                <Tooltip formatter={(value) => formatFocus(Number(value))} />
                <Legend />
                <Bar dataKey="raw" name="Raw pooled" fill="#6f8193" />
                <Bar dataKey="adjusted" name="Standardized mean" fill="#3d9cf0" />
              </BarChart>
            </ResponsiveContainer>
            <div className="axis-x-name">{axisName(focusMetric, meta?.label)}</div>
          </div>
        </div>
      ) : (
        <div className="chart-with-axes">
          <div className="axis-y-name">{report.compareLabel}</div>
          <div className="chart-body">
            <ResponsiveContainer width="100%" height={360}>
              <BarChart data={relativeBars} layout="vertical" margin={{ top: 8, right: 36, left: 8, bottom: 8 }}>
                <CartesianGrid stroke="#2a3542" />
                <XAxis
                  type="number"
                  stroke="#93a4b5"
                  domain={[-relativeDomain, relativeDomain]}
                  tickFormatter={(value) => formatSignedPct(Number(value))}
                />
                <YAxis type="category" dataKey="label" stroke="#93a4b5" width={110} />
                <ReferenceLine x={0} stroke="#c5d0da" strokeWidth={1.5} />
                <Tooltip content={<RelativeTooltip metricLabel={meta?.label || focusMetric} />} />
                <Bar dataKey="pct" name="vs own average" maxBarSize={28}>
                  {relativeBars.map((row) => (
                    <Cell
                      key={row.key}
                      fill={row.pct == null ? "#2a3542" : row.pct >= 0 ? "#e07a5f" : "#5ec2a8"}
                    />
                  ))}
                  <LabelList
                    dataKey="pct"
                    position="right"
                    formatter={(value) => formatSignedPct(typeof value === "number" ? value : Number(value))}
                    fill="#c5d0da"
                    fontSize={11}
                  />
                </Bar>
              </BarChart>
            </ResponsiveContainer>
            <div className="axis-x-name">% vs each {relativeBars[0]?.withinLabel || "group"}'s own average</div>
          </div>
        </div>
      )}
      {chart === "rawadj" ? <p className="caption">Raw pooled vs standardized (adjusted) mean.</p> : null}
      {chart === "bar" ? <p className="caption">{relativeCaption(relativeBars, report.compareLabel)}</p> : null}
    </section>
  );
}

function HeatMini({ report, metric, mode }: { report: AnalyzeReport; metric: string; mode: "adjusted" | "raw" }) {
  const agents = unique(report.interaction.map((point) => point.agent));
  const languages = unique(report.interaction.map((point) => point.language));
  const peers = report.interaction.map((point) => valueOf(point, metric, mode));
  return (
    <div className="al-matrix heat" style={{ gridTemplateColumns: `120px repeat(${Math.max(1, languages.length)}, minmax(88px, 1fr))` }}>
      <div />
      {languages.map((language) => <div key={language} className="al-head">{shortLanguage(language)}</div>)}
      {agents.map((agent) => (
        <Fragment key={agent}>
          <div className="al-head">{shortAgent(agent)}</div>
          {languages.map((language) => {
            const point = report.interaction.find((item) => item.agent === agent && item.language === language);
            const value = point ? valueOf(point, metric, mode) : null;
            return (
              <div key={`${agent}-${language}`} className={`al-cell ${point?.missing ? "missing" : ""}`}>
                {value == null ? "—" : formatMetric(metric, value, false, peers)}
                <small>n={point?.runs ?? 0}</small>
              </div>
            );
          })}
        </Fragment>
      ))}
    </div>
  );
}

function unique(values: string[]): string[] {
  return [...new Set(values)].sort();
}

function relativeCaption(bars: RelativeBar[], compareLabel: string): string {
  const method = bars[0]?.method;
  const within = bars[0]?.withinLabel;
  if (method === "within") {
    return `${compareLabel} bars are the mean of within-${within} percent gaps, not pooled ${compareLabel.toLowerCase()} totals. Center line is each ${within}'s own average. A costly model cannot lift a language just because its dollars are larger.`;
  }
  return `${compareLabel} bars are percent vs the mean of these groups. Center line is that overall average.`;
}

function RelativeTooltip({
  active,
  payload,
  metricLabel
}: {
  active?: boolean;
  payload?: Array<{ payload: RelativeBar }>;
  metricLabel: string;
}) {
  if (!active || !payload?.[0]) return null;
  const row = payload[0].payload;
  return (
    <div className="explore-tip">
      <strong>{row.label}</strong>
      <div className="mean">{formatSignedPct(row.pct)} vs each {row.withinLabel}'s own {metricLabel.toLowerCase()} average</div>
      {row.parts.map((part) => (
        <div key={part.within} className="part">
          <span>{part.label}</span>
          <span>{formatSignedPct(part.pct)}</span>
        </div>
      ))}
    </div>
  );
}
