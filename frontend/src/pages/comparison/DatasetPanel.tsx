import { Fragment, useState } from "react";
import { categoryLabel, type AnalyzeReport } from "../../comparison";
import { inclusionCaption } from "../../comparison/findings";
import { shortAgent, shortLanguage } from "../../tags";

export function DatasetPanel({
  report,
  onCell
}: {
  report: AnalyzeReport;
  onCell: (agent: string, language: string) => void;
}) {
  const [heatMode, setHeatMode] = useState<"runs" | "tasks" | "successes" | "includedAdjusted">("runs");
  const [showExcluded, setShowExcluded] = useState(false);
  const agents = unique(report.heatmap.map((cell) => cell.agent));
  const languages = unique(report.heatmap.map((cell) => cell.language));
  const max = Math.max(1, ...report.heatmap.map((cell) => Number(cell[heatMode] ?? 0)));
  const d = report.dataset;
  const s = report.support;
  return (
    <div className="overview-stack">
      <p className="caption">
        {d.selectedRuns} selected · {d.successfulRuns} passed / {d.failedRuns} failed · {d.uniqueTasks} tasks · {d.uniqueAgents}×{d.uniqueLanguages} agents×languages · {d.observedCombinations} observed / {d.missingCombinations} missing combinations.
        {" "}{inclusionCaption(report)}
      </p>
      <section>
        <div className="section-head tight">
          <h2>Coverage heatmap</h2>
          <select value={heatMode} onChange={(e) => setHeatMode(e.target.value as typeof heatMode)}>
            <option value="runs">Run count</option>
            <option value="tasks">Unique tasks</option>
            <option value="successes">Successful runs</option>
            <option value="includedAdjusted">Matched in adjusted set</option>
          </select>
        </div>
        <div className="al-matrix heat" style={{ gridTemplateColumns: `88px repeat(${Math.max(1, languages.length)}, 1fr)` }}>
          <div />
          {languages.map((language) => <div key={language} className="al-head">{shortLanguage(language)}</div>)}
          {agents.map((agent) => (
            <Fragment key={agent}>
              <div className="al-head">{shortAgent(agent)}</div>
              {languages.map((language) => {
                const cell = report.heatmap.find((item) => item.agent === agent && item.language === language);
                const missing = !cell || cell.missing;
                const value = cell ? heatmapValue(cell, heatMode) : 0;
                return (
                  <button
                    key={`${agent}-${language}`}
                    className={`al-cell ${missing ? "missing" : ""}`}
                    style={missing ? undefined : { background: `rgba(61, 156, 240, ${0.12 + 0.7 * (value / max)})` }}
                    onClick={() => onCell(agent, language)}
                  >
                    {missing ? "—" : value}
                  </button>
                );
              })}
            </Fragment>
          ))}
        </div>
      </section>
      <section>
        <h2>Agent × Language × Task type</h2>
        <div className="table-wrap">
          <table className="results-table dense">
            <thead>
              <tr>
                <th>Agent</th><th>Language</th><th>Task type</th><th>Runs</th><th>Tasks</th>
                <th>Passed</th><th>Eligible</th><th>Matched</th>
              </tr>
            </thead>
            <tbody>
              {report.combinations.map((row) => (
                <tr key={`${row.agent}-${row.language}-${row.category}`} onClick={() => onCell(row.agent, row.language)} style={{ cursor: "pointer" }}>
                  <td>{shortAgent(row.agent)}</td>
                  <td>{shortLanguage(row.language)}</td>
                  <td>{categoryLabel(row.category)}</td>
                  <td>{row.runs}</td>
                  <td>{row.tasks}</td>
                  <td>{row.successes}/{row.runs}</td>
                  <td>{row.eligibleRuns}</td>
                  <td>{row.includedAdjusted}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
      <section>
        <div className="section-head tight">
          <h2>Exclusions</h2>
          <button className="secondary" onClick={() => setShowExcluded(!showExcluded)}>{showExcluded ? "Hide" : "Show"}</button>
        </div>
        <p className="caption">
          {Object.entries(s.exclusionCounts).map(([reason, n]) => `${reason.replaceAll("_", " ")}: ${n}`).join(" · ") || "No filter exclusions."}
          {s.missing.length ? ` · ${s.missing.length} missing combinations.` : ""}
        </p>
        {showExcluded && (
          <>
            {s.missing.length > 0 && (
              <table className="results-table dense">
                <thead><tr><th>Agent</th><th>Language</th><th>Task type</th><th>Reason</th></tr></thead>
                <tbody>
                  {s.missing.map((row) => (
                    <tr key={`${row.agent}-${row.language}-${row.category}`}>
                      <td>{shortAgent(row.agent)}</td>
                      <td>{shortLanguage(row.language)}</td>
                      <td>{categoryLabel(row.category)}</td>
                      <td>{row.reason}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
            <table className="results-table dense">
              <thead><tr><th>Run</th><th>Reason</th><th>Group</th><th>Task</th></tr></thead>
              <tbody>
                {report.excluded.slice(0, 80).map((row) => (
                  <tr key={`${row.runId}-${row.reason}`}>
                    <td><a href={`/runs/${row.runId}`}>{row.runId.slice(0, 8)}</a></td>
                    <td>{row.reason.replaceAll("_", " ")}</td>
                    <td>{row.group}</td>
                    <td>{row.taskId}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </>
        )}
      </section>
    </div>
  );
}

function heatmapValue(cell: AnalyzeReport["heatmap"][number], mode: "runs" | "tasks" | "successes" | "includedAdjusted"): number {
  if (mode === "includedAdjusted") return cell.includedAdjusted ?? 0;
  return cell[mode];
}

function unique(values: string[]): string[] {
  return [...new Set(values)].sort();
}
