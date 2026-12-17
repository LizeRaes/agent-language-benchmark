import { useState } from "react";
import { Link } from "react-router-dom";
import { batchTitle, postJson, runLabel, statusLabel, type ExperimentRow, type RunRow } from "../../api";
import { api, activeStatuses, selectedIds, type BatchPreview, type Draft, type Evidence, type RunIndex, type Sources } from "./model";
import { Pager } from "./Pager";
import styles from "./Builder.module.css";

const PICKER_PAGE = 12;
const EVIDENCE_PAGE = 20;
export type PickerTab = "Runs" | "Batches";

function runMatches(run: RunRow, query: string) {
  return [runLabel(run), run.taskTitle, run.task_id, run.language, run.agent, run.model, run.modelSnapshot,
    run.experiment_name, run.skillName, run.tooling_profile, statusLabel(run.status)].join(" ").toLowerCase().includes(query);
}

export function RunLine({ id, runs }: { id: string; runs: RunIndex }) {
  const run = runs.get(id);
  return <div className={styles.runLine}>
    <Link to={"/runs/" + id}>{run ? runLabel(run) : id.slice(0, 8)}</Link>
    {run && <><strong>{run.taskTitle || run.task_id}</strong><small>{[
      run.languageLabel || run.language, run.skillName && !run.languageLabel ? run.skillName : null,
      run.agentLabel || run.agent, run.modelSnapshot || run.model || "Agent default", run.tooling_profile, statusLabel(run.status)
    ].filter(Boolean).join(" · ")}</small></>}
  </div>;
}

export default function EvidencePicker({ initialTab, draft, runs, batches, update, close, parameterExcluded }: {
  initialTab: PickerTab; draft: Draft; runs: RunIndex; batches: ExperimentRow[];
  parameterExcluded: Set<string>;
  update: (sources: Sources) => void; close: () => void;
}) {
  const [tab, setTab] = useState(initialTab);
  const [search, setSearch] = useState("");
  const [finishedOnly, setFinishedOnly] = useState(true);
  const [checked, setChecked] = useState<string[]>([]);
  const [page, setPage] = useState(0);
  const [batch, setBatch] = useState<{ row: ExperimentRow; preview: BatchPreview }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const selected = selectedIds(draft.sources, parameterExcluded);
  const excluded = new Set([...draft.sources.excluded, ...parameterExcluded]);
  const needle = search.toLowerCase().trim();
  const runRows = [...runs.values()].filter((run) => (!finishedOnly || !activeStatuses.has(run.status)) && runMatches(run, needle));
  const batchRows = batches.filter((row) => [batchTitle(row), row.summary, row.description, row.status].join(" ").toLowerCase().includes(needle));
  const count = tab === "Runs" ? runRows.length : batchRows.length;
  const pageIndex = Math.min(page, Math.max(0, Math.ceil(count / PICKER_PAGE) - 1));
  const start = pageIndex * PICKER_PAGE;

  async function inspect(row: ExperimentRow) {
    setError("");
    setBusy(true);
    try {
      const preview = await postJson<BatchPreview>(api + "/batches/" + row.id, { draft, finishedOnly: false });
      setBatch({ row, preview });
    } catch (failure) {
      setError(String(failure));
    } finally { setBusy(false); }
  }

  async function addBatch(matching: boolean) {
    if (!batch) return;
    setError("");
    setBusy(true);
    try {
      const preview = await postJson<BatchPreview>(api + "/batches/" + batch.row.id, { draft, finishedOnly: false });
      if (JSON.stringify(preview) !== JSON.stringify(batch.preview)) {
        setBatch({ ...batch, preview });
        setError("This batch changed. Review the updated snapshot and confirm again.");
        return;
      }
      const ids = matching ? preview.matching : preview.all;
      const previous = draft.sources.batches[batch.row.id] ?? [];
      update({ ...draft.sources, batches: { ...draft.sources.batches, [batch.row.id]: [...new Set([...previous, ...ids])] } });
      close();
    } catch (failure) {
      setError(String(failure));
    } finally { setBusy(false); }
  }

  return <div className={styles.stack}>
    {error && <p className="notice bad" role="alert">{error}</p>}
    {batch ? <>
      <button type="button" className="secondary" disabled={busy} onClick={() => setBatch(undefined)}>Back to batches</button>
      <h3>{batchTitle(batch.row)}</h3>
      <div className={styles.totals}>
        <span><b>{batch.preview.all.length}</b> snapshot runs</span>
        {draft.plan && <><span><b>{batch.preview.matching.length}</b> matching</span><span><b>{batch.preview.outside}</b> outside plan</span>
          <span><b>{batch.preview.unknown}</b> with different or incomplete provenance</span></>}
        <span><b>{batch.preview.pending}</b> queued / running</span><span><b>{batch.preview.ineligible}</b> ineligible</span>
      </div>
      <details><summary>Inspect snapshot runs</summary>
        <div className={styles.list}>{batch.preview.all.map((id) => <RunLine key={id} id={id} runs={runs} />)}</div>
      </details>
      <div className={styles.panelFooter}>
        <div className={styles.actions}>
          {draft.plan && <button type="button" disabled={busy || !batch.preview.matching.length} onClick={() => addBatch(true)}>Add matching runs ({batch.preview.matching.length})</button>}
          <button type="button" className={draft.plan ? "secondary" : undefined} disabled={busy || !batch.preview.all.length} onClick={() => addBatch(false)}>Add entire batch ({batch.preview.all.length})</button>
        </div>
      </div>
    </> : <>
      <div className={styles.viewTabs} aria-label="Evidence type">{(["Runs", "Batches"] as const).map((type) =>
        <button key={type} type="button" disabled={busy} aria-pressed={tab === type} onClick={() => { setTab(type); setPage(0); }}>{type}</button>)}</div>
      <label>Search {tab.toLowerCase()}<input type="search" value={search} onChange={(event) => {
        setSearch(event.target.value); setPage(0);
      }} placeholder={tab === "Runs" ? "Task, agent, model, batch or run number" : "Batch name or number"} /></label>
      {tab === "Runs" && <label className={styles.check}><input type="checkbox" checked={finishedOnly}
        onChange={(event) => { setFinishedOnly(event.target.checked); setPage(0); }} /> Show finished runs only</label>}
      {!count && <p className="hint">No {tab.toLowerCase()} match this search.</p>}
      <div className={styles.list}>
        {tab === "Runs" ? runRows.slice(start, start + PICKER_PAGE).map((run) => <div key={run.id} className={styles.listRow}>
          <label className={styles.rowCheck}>
            <input type="checkbox" aria-label={"Select " + runLabel(run)} checked={checked.includes(run.id)}
              disabled={selected.has(run.id) || excluded.has(run.id)}
              onChange={() => setChecked((previous) => previous.includes(run.id) ? previous.filter((id) => id !== run.id) : [...previous, run.id])} />
          </label>
          <RunLine id={run.id} runs={runs} />
          {selected.has(run.id) || excluded.has(run.id) ? <span className="hint">{excluded.has(run.id) ? "Excluded" : "Selected"}</span> :
            <button type="button" className="secondary compact" onClick={() => update({
              ...draft.sources, manual: [...new Set([...draft.sources.manual, run.id])]
            })}>Add</button>}
        </div>) : batchRows.slice(start, start + PICKER_PAGE).map((row) => <div key={row.id} className={styles.listRow}>
          <div className={styles.runLine}><strong>{batchTitle(row)}</strong>
            <small>{row.run_count} runs · {statusLabel(row.status)}{draft.sources.batches[row.id] ? " · Linked source" : ""}</small>
          </div>
          <button type="button" className="secondary compact" disabled={busy} onClick={() => inspect(row)}>Preview batch</button>
        </div>)}
      </div>
      <Pager count={count} page={pageIndex} setPage={setPage} pageSize={PICKER_PAGE} />
      {tab === "Runs" && <div className={styles.panelFooter}><button type="button"
        disabled={!checked.some((id) => !selected.has(id) && !excluded.has(id))} onClick={() => {
          update({ ...draft.sources, manual: [...new Set([...draft.sources.manual, ...checked.filter((id) => !excluded.has(id))])] });
          setChecked([]);
        }}>Add {checked.filter((id) => !selected.has(id) && !excluded.has(id)).length} checked runs</button></div>}
    </>}
  </div>;
}

export function SelectedRuns({ draft, evidence, runs, batches, busy, update, open, parameterExcluded }: {
  draft: Draft; evidence: Evidence[]; runs: RunIndex; batches: ExperimentRow[]; busy: boolean;
  parameterExcluded: Set<string>;
  update: (sources: Sources) => void; open: (tab: PickerTab) => void;
}) {
  const [filter, setFilter] = useState("all");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const selected = selectedIds(draft.sources, parameterExcluded);
  const fits = new Map(evidence.map((entry) => [entry.id, entry]));
  const batchLabels = new Map(batches.map((row) => [row.id, batchTitle(row)]));
  const manuallyExcluded = new Set(draft.sources.excluded);
  const excluded = new Set([...manuallyExcluded, ...evidence.filter((entry) => parameterExcluded.has(entry.id)).map((entry) => entry.id)]);
  const ids = [...selected, ...excluded].filter((id) => {
    const run = runs.get(id);
    return !search.trim() || Boolean(run && runMatches(run, search.trim().toLowerCase()));
  }).filter((id) => {
    const entry = fits.get(id);
    switch (filter) {
      case "excluded": return excluded.has(id);
      case "pending": return selected.has(id) && entry?.pending;
      case "ineligible": return selected.has(id) && entry && !entry.eligible && !entry.pending;
      case "outside": return selected.has(id) && entry?.fit === "Outside plan";
      case "unknown": return selected.has(id) && entry?.reason === "Run provenance differs or is incomplete";
      default: return true;
    }
  });
  const pageIndex = Math.min(page, Math.max(0, Math.ceil(ids.length / EVIDENCE_PAGE) - 1));
  return <section className={styles.card}>
    <div className={styles.heading}>
      <div><h2>Selected runs</h2><p className="hint">{selected.size} unique selected · {excluded.size} excluded</p></div>
      <div className={styles.actions}>
        <button type="button" className="secondary" disabled={busy} onClick={() => open("Runs")}>Link runs</button>
        <button type="button" className="secondary" disabled={busy} onClick={() => open("Batches")}>Link batches</button>
      </div>
    </div>
    {Object.entries(draft.sources.batches).length > 0 && <details className={styles.sources}>
      <summary>Linked batches ({Object.keys(draft.sources.batches).length})</summary>
      <div className={styles.list}>{Object.entries(draft.sources.batches).map(([id, members]) => <div className={styles.listRow} key={id}>
        <div><Link to={"/live?batchId=" + id}>{batchLabels.get(id) ?? "Batch " + id.slice(0, 8)}</Link><small>{members.length} snapshot runs</small></div>
        <button type="button" className="secondary compact" disabled={busy} onClick={() => {
          const batches = { ...draft.sources.batches };
          delete batches[id];
          update({ ...draft.sources, batches });
        }}>Remove source</button>
      </div>)}</div>
    </details>}
    <div className={styles.controls}>
      <label>Filter evidence<select value={filter} onChange={(event) => { setFilter(event.target.value); setPage(0); }}>
        <option value="all">All evidence</option><option value="excluded">Excluded</option><option value="pending">Queued / running</option>
        <option value="ineligible">Ineligible</option>
        {draft.plan && <><option value="outside">Outside plan</option><option value="unknown">Different or incomplete provenance</option></>}
      </select></label>
      <label>Search selected runs<input type="search" value={search} onChange={(event) => { setSearch(event.target.value); setPage(0); }} /></label>
    </div>
    {!ids.length && <p className="hint">{selected.size || excluded.size ? "No evidence in this view." : "Link runs or batches to start building this comparison."}</p>}
    {!!ids.length && <div className={styles.scroll}>
      <table className={styles.table}><thead><tr><th>Run</th><th>Sources</th><th>Plan fit and eligibility</th><th>Selection</th></tr></thead>
        <tbody>{ids.slice(pageIndex * EVIDENCE_PAGE, (pageIndex + 1) * EVIDENCE_PAGE).map((id) => {
          const entry = fits.get(id);
          const direct = draft.sources.manual.includes(id);
          const linked = Object.entries(draft.sources.batches).filter(([, members]) => members.includes(id));
          return <tr key={id}>
            <td><RunLine id={id} runs={runs} /></td>
            <td>{direct && <div>Individual selection</div>}{draft.sources.matching?.includes(id) && <div>Coverage match</div>}{linked.map(([key]) => <div key={key}>{batchLabels.get(key) ?? "Batch " + key.slice(0, 8)}</div>)}</td>
            <td>{entry ? <><div>{entry.fit}</div>
              <small>{entry.pending ? "Queued / running" : entry.eligible ? "Eligible" : "Ineligible"}{entry.reason && " · " + entry.reason}</small></> : "Checking fit…"}</td>
            <td>{parameterExcluded.has(id) ? <span className="hint">Excluded by filter</span> :
              <button type="button" className="secondary compact" disabled={busy} onClick={() => update({
                ...draft.sources, excluded: manuallyExcluded.has(id) ? draft.sources.excluded.filter((key) => key !== id) : [...draft.sources.excluded, id]
              })}>{manuallyExcluded.has(id) ? "Restore" : "Exclude"}</button>}</td>
          </tr>;
        })}</tbody>
      </table>
    </div>}
    <Pager count={ids.length} page={pageIndex} setPage={setPage} pageSize={EVIDENCE_PAGE} />
  </section>;
}
