import { useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { runLabel, statusLabel, type RunRow } from "../../api";
import { categoryLabel, formatMetric, type AnalyzeReport } from "../../comparison";
import { AgentChip, LanguageChip, ModelChip, TaskChip } from "../../tags";

export function RunsPanel({
  runs,
  report,
  agentFilter,
  languageFilter
}: {
  runs: RunRow[];
  report: AnalyzeReport | null;
  agentFilter: string[];
  languageFilter: string[];
}) {
  const [q, setQ] = useState("");
  const excluded = new Map((report?.excluded ?? []).map((row) => [row.runId, row.reason]));
  const matchedCombos = new Set(
    (report?.heatmap ?? [])
      .filter((cell) => (cell.includedAdjusted ?? 0) > 0)
      .map((cell) => `${cell.agent}|${cell.language}`)
  );
  const rows = useMemo(() => {
    return runs.filter((run) => {
      if (agentFilter.length && !agentFilter.includes(run.agent)) return false;
      if (languageFilter.length && !languageFilter.includes(run.languageKey || run.language)) return false;
      if (!q) return true;
      const hay = `${runLabel(run)} ${run.agent} ${run.languageLabel || run.language} ${run.task_id} ${run.status} ${run.modelSnapshot || run.model || ""}`.toLowerCase();
      return hay.includes(q.toLowerCase());
    });
  }, [runs, q, agentFilter, languageFilter]);

  return (
    <section>
      <div className="section-head tight">
        <h2>Runs</h2>
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search runs" />
      </div>
      <div className="table-wrap">
        <table className="results-table dense">
          <thead>
            <tr>
              <th>Run</th>
              <th>Agent</th>
              <th>Model</th>
              <th>Language</th>
              <th>Task</th>
              <th>Outcome</th>
              <th>Tokens</th>
              <th>ΔLOC</th>
              <th>In comparison</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((run) => {
              const tokens = Number(run.live_total_tokens ?? 0) || (Number(run.live_input_tokens ?? 0) + Number(run.live_output_tokens ?? 0));
              const lines = Number(run.live_lines_added ?? 0);
              const removed = Number(run.live_lines_removed ?? 0);
              const reason = excluded.get(run.id);
              const comboKey = `${run.agent}|${run.languageKey || run.language}`;
              const inclusion = reason
                ? reason.replaceAll("_", " ")
                : matchedCombos.has(comboKey)
                  ? "matched"
                  : "selected · descriptive";
              return (
                <tr key={run.id}>
                  <td><Link to={`/runs/${run.id}`}>{runLabel(run)}</Link></td>
                  <td><AgentChip id={run.agent} label={run.agentLabel} /></td>
                  <td><ModelChip model={run.modelSnapshot || run.model_snapshot || run.model} /></td>
                  <td><LanguageChip id={run.languageKey || run.language} label={run.languageLabel} /></td>
                  <td><TaskChip id={run.task_id} title={run.taskTitle} /> {categoryLabel(run.category)}</td>
                  <td>{statusLabel(run.status)}</td>
                  <td>{tokens ? formatMetric("tokens.total", tokens) : "—"}</td>
                  <td>{lines || removed ? `+${lines} / −${removed}` : "—"}</td>
                  <td>{inclusion}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </section>
  );
}
