import { useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { formatAgentTime } from "../components/EstimateSummary";
import BatchOriginTag from "../components/BatchOriginTag";
import ExperimentContext from "../components/ExperimentContext";
import { batchTitle, comparisonTitle, formatUsd, getJson, postJson, runLabel, statusLabel, type ExperimentRow } from "../api";

export default function BatchesPage() {
  const [search, setSearch] = useSearchParams();
  const batchId = search.get("batchId");
  const [detail, setDetail] = useState<ExperimentRow | null>(null);
  const [batches, setBatches] = useState<ExperimentRow[]>([]);
  const [comparisons, setComparisons] = useState<ExperimentRow[]>([]);
  const [selected, setSelected] = useState<Record<string, boolean>>({});
  const [groupName, setGroupName] = useState("");
  const [groupDescription, setGroupDescription] = useState("");
  const [existingId, setExistingId] = useState("");
  const [panel, setPanel] = useState<null | "new" | "existing">(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function refresh() {
    const [nextBatches, nextComparisons] = await Promise.all([
      getJson<ExperimentRow[]>("/api/experiments"),
      getJson<ExperimentRow[]>("/api/comparisons")
    ]);
    setBatches(nextBatches);
    setComparisons(nextComparisons);
  }

  useEffect(() => {
    refresh().catch((e) => setError(e instanceof Error ? e.message : String(e)));
  }, []);

  useEffect(() => {
    setDetail(null);
    if (!batchId) return;
    let active = true;
    getJson<ExperimentRow>("/api/experiments/" + encodeURIComponent(batchId))
      .then((batch) => { if (active) setDetail(batch); })
      .catch((failure) => { if (active) setError(String(failure)); });
    return () => { active = false; };
  }, [batchId]);

  const ids = Object.keys(selected).filter((id) => selected[id]);
  const noneSelected = ids.length === 0;
  const selectedBatches = batches.filter((batch) => selected[batch.id]);

  useEffect(() => {
    if (noneSelected) setPanel(null);
  }, [noneSelected]);

  function toggle(id: string) {
    setSelected((current) => ({ ...current, [id]: !current[id] }));
  }

  function toggleAll() {
    if (ids.length === batches.length) {
      setSelected({});
      return;
    }
    const next: Record<string, boolean> = {};
    for (const batch of batches) next[batch.id] = true;
    setSelected(next);
  }

  async function createGroup() {
    setBusy(true);
    setError(null);
    try {
      const created = await postJson<ExperimentRow>("/api/comparisons", {
        name: groupName.trim(),
        description: groupDescription.trim() || undefined,
        batchIds: ids
      });
      setSelected({});
      setGroupName("");
      setGroupDescription("");
      setPanel(null);
      window.location.href = `/results/${created.id}`;
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  async function pauseSelected(action: "pause" | "resume") {
    setBusy(true);
    setError(null);
    try {
      await postJson(`/api/experiments/${action}`, { batchIds: ids });
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  async function addToExistingWith(comparisonId: string) {
    if (!comparisonId) return;
    setBusy(true);
    setError(null);
    try {
      await postJson(`/api/comparisons/${comparisonId}/batches`, { batchIds: ids });
      setSelected({});
      setExistingId("");
      setPanel(null);
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      <h1>Batches</h1>
      <p className="lede">
        A batch is one launch. Add a whole batch to a comparison — runs already in that comparison stay there once.
      </p>
      {error && <div className="notice">{error}</div>}
      {detail && <section className="card">
        <div className="batch-heading">
          <h2>{batchTitle(detail)}</h2>
          <BatchOriginTag origin={detail.launch_origin} />
        </div>
        <p>{detail.planned_attempts} new attempts · {detail.reusedRuns?.length || 0} reused runs</p>
        {detail.researchQuestion && <p><strong>Research question</strong> {detail.researchQuestion}</p>}
        {detail.hypothesis && <p><strong>Hypothesis</strong> {detail.hypothesis}</p>}
        {detail.context && <ExperimentContext context={detail.context} provenance={detail.provenanceVariation} />}
        {!!detail.runs?.length && <details>
          <summary>Runs launched in this batch ({detail.runs.length})</summary>
          <ul>{detail.runs.map((run) => (
            <li key={run.id}><Link to={"/runs/" + run.id}>{runLabel(run)}</Link> · {run.taskTitle || run.task_id} · {statusLabel(run.status)}</li>
          ))}</ul>
        </details>}
        {!!detail.reusedRuns?.length && <details>
          <summary>Reused runs</summary>
          <ul>{detail.reusedRuns.map((run) => (
            <li key={run.id}><Link to={"/runs/" + run.id}>{runLabel(run)}</Link> · {run.task_id} · {statusLabel(run.status)}</li>
          ))}</ul>
        </details>}
        <button type="button" className="text-btn" onClick={() => setSearch({})}>Close details</button>
      </section>}
      <div className="card picker-bar">
        <div className="picker-actions">
          <button
            className={panel === "new" ? undefined : "secondary"}
            onClick={() => setPanel(panel === "new" ? null : "new")}
            disabled={busy || noneSelected}
          >
            Add to new comparison
          </button>
          <button
            className={panel === "existing" ? undefined : "secondary"}
            onClick={() => setPanel(panel === "existing" ? null : "existing")}
            disabled={busy || noneSelected}
          >
            Add to existing
          </button>
          <button
            className="secondary"
            disabled={busy || noneSelected || !selectedBatches.some((batch) => batch.status === "running")}
            onClick={() => pauseSelected("pause")}
          >
            Pause batch
          </button>
          <button
            className="secondary"
            disabled={busy || noneSelected || !selectedBatches.some((batch) => batch.status === "paused")}
            onClick={() => pauseSelected("resume")}
          >
            Resume batch
          </button>
          <button
            className="secondary"
            disabled={busy || noneSelected}
            onClick={() => {
              window.location.href = `/performance?${ids.map((id) => `batchId=${encodeURIComponent(id)}`).join("&")}`;
            }}
          >
            Measure performance
          </button>
        </div>
        {panel === "new" && (
          <div className="picker-panel">
            <label>Comparison name
              <input value={groupName} onChange={(e) => setGroupName(e.target.value)} placeholder="Required" autoFocus />
            </label>
            <label>Description (optional)
              <textarea
                value={groupDescription}
                onChange={(e) => setGroupDescription(e.target.value)}
                placeholder="Why this comparison exists"
              />
            </label>
            <button onClick={createGroup} disabled={busy || noneSelected || !groupName.trim()}>Create comparison</button>
          </div>
        )}
        {panel === "existing" && (
          <div className="picker-panel">
            <label>Comparison
              <select
                value={existingId}
                autoFocus
                onChange={(e) => {
                  const id = e.target.value;
                  setExistingId(id);
                  if (id) addToExistingWith(id);
                }}
              >
                <option value="">Choose a comparison…</option>
                {comparisons.map((comparison) => (
                  <option key={comparison.id} value={comparison.id}>{comparisonTitle(comparison)}</option>
                ))}
              </select>
            </label>
          </div>
        )}
      </div>
      <div className="card">
        <table>
          <thead>
            <tr>
              <th>
                <input type="checkbox" checked={batches.length > 0 && ids.length === batches.length} onChange={toggleAll} />
                {ids.length > 0 ? <span className="select-count">{ids.length}</span> : null}
              </th>
              <th>Batch</th>
              <th>Origin</th>
              <th>Status</th>
              <th>Runs</th>
              <th>Passed</th>
              <th>Est. spend</th>
              <th>Summary</th>
            </tr>
          </thead>
          <tbody>
            {batches.map((batch) => (
              <tr key={batch.id}>
                <td><input type="checkbox" checked={!!selected[batch.id]} onChange={() => toggle(batch.id)} /></td>
                <td>
                  <Link to={"/batches?batchId=" + batch.id}>{batchTitle(batch)}</Link>
                  <div className="split">{formatDate(batch.created_at)} · <Link to={"/live?batchId=" + batch.id}>live monitor</Link> · <Link to={`/performance?batchId=${batch.id}`}>performance</Link></div>
                </td>
                <td><BatchOriginTag origin={batch.launch_origin} /></td>
                <td>
                  <span className={`badge ${badge(batch.status)}`}>{batchStatus(batch.status)}</span>
                </td>
                <td>{Number(batch.run_count ?? 0)}</td>
                <td>{Number(batch.successes ?? 0)}</td>
                <td>
                  {formatUsd(batch.estimatedCostUsd)}
                  {batch.estimatedTotalCostUsd != null && <div className="split">
                    {formatUsd(batch.estimatedTotalCostUsd)} est. total · {formatAgentTime(batch.estimatedAgentSeconds)} agent time
                  </div>}
                </td>
                <td className="note-cell">{batch.description || batch.summary}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {batches.length === 0 && (
          <p className="lede">No batches yet. Launch one from <Link to="/setup">Launch batch</Link>.</p>
        )}
      </div>
    </div>
  );
}

function formatDate(value?: string): string {
  if (!value) return "";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString();
}

function batchStatus(status: string): string {
  if (status === "succeeded") return "Finished";
  if (status === "queued") return "Queued";
  if (status === "running") return "Running";
  if (status === "cancelled") return "Stopped";
  if (status === "paused") return "Paused";
  if (status === "timed_out") return "Timed out";
  return status.replaceAll("_", " ");
}

function badge(status: string): string {
  if (status === "succeeded") return "ok";
  if (status === "invalid") return "muted";
  if (status === "failed" || status === "infrastructure_error" || status === "timed_out" || status === "cancelled") return "bad";
  return "warn";
}
