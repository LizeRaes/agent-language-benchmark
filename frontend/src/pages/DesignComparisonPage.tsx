import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import { Link, useLocation, useSearchParams } from "react-router-dom";
import EstimateSummary, { type WorkEstimate } from "../components/EstimateSummary";
import { comparisonTitle, getJson, postJson, putJson, type ExperimentRow, type RunRow } from "../api";
import ExperimentContext, { type ContextSummary } from "../components/ExperimentContext";
import { useBatchCatalog } from "../components/useBatchCatalog";
import BatchFields, { initialLaunchFields, launchFieldsFromMatrix, launchMatrix } from "./BatchFields";
import EvidencePicker, { RunLine, SelectedRuns } from "./builder/EvidencePicker";
import AnalysisSetup from "./builder/AnalysisSetup";
import type { AnalysisSettings, OverviewData } from "../comparison/overview";
import { api, configurationTitle, emptyDraft, selectedIds, type Confirmation, type Coverage, type CoverageRow, type Draft,
  type Editor, type Plan, type Review, type ReviewOptions, type RunIndex, type Saved, type Sources } from "./builder/model";
import styles from "./builder/Builder.module.css";

type Edit = { name: string; notes: string; hypothesis: string; sources: Sources; editor: Editor; analysis?: AnalysisSettings };
type History = { current: Edit; before: Edit[]; after: Edit[]; group?: string };
type SaveState = { saved?: Saved; key: string };
type LaunchAttempt = { key: string; id: string; options: ReviewOptions; token: string; requestId: string };
type Panel = "picker" | "runs";

function fromDraft(draft: Draft): Edit {
  return {
    name: draft.name ?? "", notes: draft.notes ?? "", hypothesis: draft.hypothesis ?? "",
    sources: { ...draft.sources, matching: [] },
    analysis: draft.analysis ?? undefined,
    editor: draft.editor ?? {
      fields: draft.plan ? launchFieldsFromMatrix(draft.plan.request) : initialLaunchFields,
      omittedMatches: [], omittedMissing: []
    }
  };
}

function previewKey(edit: Edit, existing: Plan | null) {
  const { matrix } = launchMatrix(edit.editor.fields);
  return matrix ? JSON.stringify({
    matrix: { ...existing?.request, ...matrix, batchTimeout: matrix.batchTimeout ?? null },
    taskTypes: existing?.taskTypes ?? []
  }) : "";
}

function outgoing(edit: Edit, plan: Plan | null, matching: string[]): Draft {
  return { ...edit, plan, sources: { ...edit.sources, matching }, revision: 0 };
}

function toggle(items: string[], id: string) {
  return items.includes(id) ? items.filter((item) => item !== id) : [...items, id];
}

export default function DesignComparisonPage() {
  const catalog = useBatchCatalog();
  const [params, setParams] = useSearchParams();
  const { hash } = useLocation();
  const initialId = useRef(params.get("id"));
  const titleRef = useRef<HTMLInputElement>(null);
  const [history, setHistory] = useState<History>(() => ({ current: fromDraft(emptyDraft), before: [], after: [] }));
  const [state, setState] = useState<SaveState>({ key: "" });
  const savedRef = useRef<SaveState>({ key: "" });
  const savingRef = useRef<Promise<Saved> | undefined>(undefined);
  const launchAttempt = useRef<LaunchAttempt | undefined>(undefined);
  const [comparisons, setComparisons] = useState<ExperimentRow[]>([]);
  const [batches, setBatches] = useState<ExperimentRow[]>([]);
  const [runs, setRuns] = useState<RunIndex>(new Map());
  const [recorded, setRecorded] = useState<{ id: string; data: OverviewData }>();
  const [basePlan, setBasePlan] = useState<Plan | null>(null);
  const [preview, setPreview] = useState<{ key: string; plan: Plan }>();
  const [coverage, setCoverage] = useState<{ key: string; value: Coverage }>();
  const [refreshCount, refreshCoverage] = useState(0);
  const [panel, setPanel] = useState<Panel>();
  const [busy, setBusy] = useState(Boolean(initialId.current));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [previewError, setPreviewError] = useState("");
  const [coverageError, setCoverageError] = useState("");
  const [notice, setNotice] = useState<{ text: string; batch?: string }>();

  const edit = history.current;
  const id = state.saved?.id ?? "";
  const membership = state.saved?.draft.sources;
  useEffect(() => {
    if (!id) return;
    let active = true;
    getJson<OverviewData>(`/api/comparisons/${id}/overview`).then((data) => {
      if (active) setRecorded({ id, data });
    }).catch(() => { if (active) setRecorded(undefined); });
    return () => { active = false; };
  }, [id, membership]);
  useEffect(() => {
    if (!busy && hash === "#analysis-setup") document.getElementById("analysis-setup")?.scrollIntoView();
  }, [busy, hash]);
  const matrixKey = previewKey(edit, basePlan);
  const resolved = preview?.key === matrixKey ? preview.plan : undefined;
  const plan = resolved?.configurations.length ? resolved : null;
  const pendingPlan = Boolean(matrixKey && !resolved && !previewError);
  const durablePlan = matrixKey && !resolved ? state.saved?.draft.plan ?? null : plan;
  const coverageKey = JSON.stringify({ plan, sources: edit.sources, revision: 0 });
  const value = coverage?.key === coverageKey ? coverage.value : undefined;
  const parameterExcluded = new Set(value?.parameterExcluded);
  const checkingMatches = pendingPlan || Boolean(plan && !value && !coverageError);
  const rows = value?.rows ?? [];
  const omittedMatches = new Set(edit.editor.omittedMatches);
  const omittedMissing = new Set(edit.editor.omittedMissing);
  const matches = [...new Set(rows.filter((row) => !omittedMatches.has(row.configuration.id)).flatMap((row) => row.available))];
  const missing = rows.map((row) => ({
    ...row,
    count: Math.max(0, row.remaining - (omittedMatches.has(row.configuration.id) ? 0 : row.available.length))
  })).filter((row) => row.count > 0);
  const scheduled = missing.filter((row) => !row.blocker && !omittedMissing.has(row.configuration.id));
  const queueCount = scheduled.reduce((total, row) => total + row.count, 0);
  const projected = scheduled.reduce<WorkEstimate>((total, row) => {
    const estimate = value?.estimates?.[row.configuration.id];
    if (!estimate) return total;
    return {
      costUsd: total.costUsd + estimate.costUsd * row.count,
      agentSeconds: total.agentSeconds + estimate.agentSeconds * row.count,
      assumedCost: total.assumedCost || estimate.assumedCost,
      assumedTime: total.assumedTime || estimate.assumedTime
    };
  }, { costUsd: 0, agentSeconds: 0 });
  const matchingForSave = value && plan ? matches : durablePlan?.version === state.saved?.draft.plan?.version
    ? state.saved?.draft.sources.matching ?? [] : [];
  const draft = outgoing(edit, durablePlan, matchingForSave);
  const saveKey = JSON.stringify(draft);
  const latest = useRef({ draft, key: saveKey });
  latest.current = { draft, key: saveKey };
  const dirty = state.key !== saveKey;
  const context = resolved?.context ?? currentContext(edit.editor, catalog);

  function change(update: (current: Edit) => Edit, group?: string) {
    setHistory((current) => ({
      current: update(current.current),
      before: group && group === current.group ? current.before : [...current.before.slice(-99), current.current],
      after: [], group
    }));
    setNotice(undefined);
  }

  function finishTyping() {
    setHistory((current) => current.group ? { ...current, group: undefined } : current);
  }

  function move(redo: boolean) {
    setHistory((current) => {
      if (redo) return current.after.length ? {
        before: [...current.before, current.current], current: current.after[0], after: current.after.slice(1)
      } : current;
      return current.before.length ? {
        before: current.before.slice(0, -1), current: current.before[current.before.length - 1], after: [current.current, ...current.after]
      } : current;
    });
    setNotice(undefined);
  }

  const refreshLists = useCallback(async () => {
    const [nextComparisons, nextBatches, nextRuns] = await Promise.all([
      getJson<ExperimentRow[]>("/api/comparisons"), getJson<ExperimentRow[]>("/api/experiments"),
      getJson<RunRow[]>("/api/runs?includeArchived=true")
    ]);
    setComparisons(nextComparisons);
    setBatches(nextBatches);
    setRuns(new Map(nextRuns.map((run) => [run.id, run])));
  }, []);

  function rememberSaved(saved: Saved | undefined, key: string) {
    const next = { saved, key };
    savedRef.current = next;
    setState(next);
  }

  function install(saved?: Saved) {
    const next = fromDraft(saved?.draft ?? emptyDraft);
    const savedPlan = saved?.draft.plan ?? null;
    setBasePlan(savedPlan);
    setPreview(savedPlan ? { key: previewKey(next, savedPlan), plan: savedPlan } : undefined);
    setHistory({ current: next, before: [], after: [] });
    rememberSaved(saved, JSON.stringify(outgoing(next, savedPlan, saved?.draft.sources.matching ?? [])));
    launchAttempt.current = undefined;
    setNotice(undefined);
    setPanel(undefined);
    setCoverage(undefined);
    setPreviewError("");
    setCoverageError("");
  }

  const persist = useCallback(async () => {
    while (savingRef.current) await savingRef.current;
    const previous = savedRef.current;
    const snapshot = latest.current;
    if (!snapshot.draft.name.trim()) return previous.saved;
    if (previous.saved && previous.key === snapshot.key) return previous.saved;
    const body = {
      draft: { ...snapshot.draft, revision: previous.saved?.draft.revision ?? 0 },
      replacePlan: (previous.saved?.draft.plan?.version ?? null) !== (snapshot.draft.plan?.version ?? null)
    };
    const operation = previous.saved
      ? putJson<Saved>(api + "/" + previous.saved.id, body)
      : postJson<Saved>(api, body);
    savingRef.current = operation;
    setSaving(true);
    try {
      const saved = await operation;
      rememberSaved(saved, snapshot.key);
      setError("");
      if (!previous.saved) {
        setParams({ id: saved.id }, { replace: true });
        refreshLists().catch((failure) => setError(String(failure)));
      }
      return saved;
    } finally {
      savingRef.current = undefined;
      setSaving(false);
    }
  }, [refreshLists, setParams]);

  useEffect(() => {
    refreshLists().catch((failure) => setError(String(failure)));
    if (!initialId.current) return;
    getJson<Saved>(api + "/" + initialId.current).then(install)
      .catch((failure) => setError(String(failure))).finally(() => setBusy(false));
  }, [refreshLists]);

  useEffect(() => {
    if (!dirty || busy || checkingMatches || !edit.name.trim()) return;
    const timer = window.setTimeout(() => void persist().catch((failure) => setError(String(failure))), 550);
    return () => window.clearTimeout(timer);
  }, [busy, checkingMatches, dirty, edit.name, persist, saveKey]);

  useEffect(() => {
    const keyboard = (event: KeyboardEvent) => {
      const target = event.target;
      if (busy || panel || target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement ||
        (target instanceof HTMLElement && target.isContentEditable) || !(event.metaKey || event.ctrlKey)) return;
      if (event.key.toLowerCase() === "z" || (event.ctrlKey && event.key.toLowerCase() === "y")) {
        event.preventDefault();
        move(event.shiftKey || event.key.toLowerCase() === "y");
      }
    };
    window.addEventListener("keydown", keyboard);
    return () => window.removeEventListener("keydown", keyboard);
  }, [busy, panel]);

  useEffect(() => {
    setPreviewError("");
    if (!matrixKey || catalog.loading || catalog.error || preview?.key === matrixKey) return;
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      postJson<Plan>(api + "/plan", JSON.parse(matrixKey)).then((value) => {
        if (!controller.signal.aborted) setPreview({ key: matrixKey, plan: value });
      }).catch((failure) => { if (!controller.signal.aborted) setPreviewError(String(failure)); });
    }, 180);
    return () => { controller.abort(); window.clearTimeout(timer); };
  }, [catalog.error, catalog.loading, matrixKey, preview?.key]);

  useEffect(() => {
    let live = true;
    const timer = window.setTimeout(() => {
      postJson<Coverage>(api + "/coverage", JSON.parse(coverageKey)).then((result) => {
        if (live) { setCoverage({ key: coverageKey, value: result }); setCoverageError(""); }
      }).catch((failure) => { if (live) setCoverageError(String(failure)); });
    }, 100);
    return () => { live = false; window.clearTimeout(timer); };
  }, [coverageKey, refreshCount]);

  useEffect(() => {
    if (!plan) return;
    const timer = window.setInterval(() => refreshCoverage((count) => count + 1), 4000);
    return () => window.clearInterval(timer);
  }, [plan]);

  async function open(nextId: string) {
    if (nextId === id) return;
    setBusy(true);
    setError("");
    try {
      if (dirty && edit.name.trim()) await persist();
      const next = nextId ? await getJson<Saved>(api + "/" + nextId) : undefined;
      install(next);
      setParams(nextId ? { id: nextId } : {}, { replace: true });
    } catch (failure) {
      setError(String(failure));
    } finally {
      setBusy(false);
    }
  }

  async function save() {
    if (!edit.name.trim()) { titleRef.current?.focus(); return; }
    try {
      await persist();
      setNotice({ text: "Comparison saved." });
    } catch (failure) { setError(String(failure)); }
  }

  async function launch() {
    if (!edit.name.trim()) { titleRef.current?.focus(); return; }
    if (!plan || !queueCount || busy || !value) return;
    setBusy(true);
    setError("");
    setNotice(undefined);
    const expected = scheduled.map((row) => [row.configuration.id, row.count]);
    const key = JSON.stringify([plan.version, expected]);
    try {
      let attempt = launchAttempt.current;
      if (!attempt || attempt.key !== key) {
        const saved = await persist();
        if (!saved) return;
        const options: ReviewOptions = {
          configurationIds: scheduled.map((row) => row.configuration.id), reuse: false, chosen: null, extra: null
        };
        const review = await postJson<Review>(api + "/" + saved.id + "/review", options);
        if (review.issue) throw new Error(review.issue);
        const reviewed = new Map(review.rows.map((row) => [row.configuration.id, row.queued]));
        if (review.queueCount !== queueCount || scheduled.some((row) => reviewed.get(row.configuration.id) !== row.count)) {
          refreshCoverage((count) => count + 1);
          throw new Error(review.rows.find((row) => row.blocker)?.blocker || "The gap counts changed. Review the updated list and launch again.");
        }
        attempt = { key, id: saved.id, options, token: review.token, requestId: crypto.randomUUID() };
        launchAttempt.current = attempt;
      }
      const result = await postJson<Confirmation>(api + "/" + attempt.id + "/confirm", attempt);
      launchAttempt.current = undefined;
      if (!result.receipt) {
        refreshCoverage((count) => count + 1);
        throw new Error("The gap counts changed. Review the updated list and launch again.");
      }
      const batch = result.receipt.batchId;
      if (batch) {
        const members = result.saved.draft.sources.batches[batch];
        const attach = (item: Edit): Edit => ({
          ...item, sources: { ...item.sources, batches: { ...item.sources.batches, [batch]: members } }
        });
        setHistory((current) => ({
          current: attach(current.current), before: current.before.map(attach), after: current.after.map(attach)
        }));
      }
      const snap = latest.current.draft;
      rememberSaved(result.saved, JSON.stringify({
        ...snap, sources: { ...snap.sources, batches: result.saved.draft.sources.batches }
      }));
      setNotice({ text: `${result.receipt.queued} ${result.receipt.queued === 1 ? "run" : "runs"} queued and linked to this comparison.`, batch: batch ?? undefined });
      void refreshLists().catch((failure) => setError(String(failure)));
      refreshCoverage((count) => count + 1);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure));
    } finally {
      setBusy(false);
    }
  }

  const differentContext = new Set(rows.flatMap((row) => row.contextDifferences ?? []));
  const currentEvidence = [...(value?.evidence ?? []), ...matches.map((id) => ({
    id, fit: "In plan", eligible: true, pending: false, status: runs.get(id)?.status ?? "",
    reason: differentContext.has(id) ? "Run provenance differs or is incomplete" : ""
  }))];
  const counts = selectedIds(draft.sources, parameterExcluded).size;
  const updateSources = (sources: Sources) => change((current) => ({ ...current, sources: { ...sources, matching: [] } }));
  const changeGroup = (key: "omittedMatches" | "omittedMissing", id: string) => change((current) => ({
    ...current, editor: { ...current.editor, [key]: toggle(current.editor[key], id) }
  }));

  return <div className={styles.page}>
    <h1>Design comparison</h1>
    <section className={styles.card}>
      <div className={styles.heading}>
        <label className={styles.open}>Open comparison<select value={id} disabled={busy} onChange={(event) => void open(event.target.value)}>
          <option value="">New comparison</option>
          {id && !comparisons.some((row) => row.id === id) && <option value={id}>{state.saved?.draft.name}</option>}
          {comparisons.map((row) => <option key={row.id} value={row.id}>{comparisonTitle(row)}</option>)}
        </select></label>
        <div className={styles.actions}>
          <button type="button" className="secondary" disabled={busy || !history.before.length} onClick={() => move(false)}>Undo</button>
          <button type="button" className="secondary" disabled={busy || !history.after.length} onClick={() => move(true)}>Redo</button>
          {id && <Link to={"/results/" + id}>View results</Link>}
        </div>
      </div>
      <label className={styles.title}>Comparison title<input ref={titleRef} value={edit.name} disabled={busy}
        placeholder="Name this comparison" onBlur={finishTyping}
        onChange={(event) => { const name = event.target.value; change((current) => ({ ...current, name }), "name"); }} /></label>
      <label>Notes<textarea aria-label="Notes" value={edit.notes} rows={3} disabled={busy} onBlur={finishTyping}
        onChange={(event) => { const notes = event.target.value; change((current) => ({ ...current, notes }), "notes"); }} /></label>
    </section>
    <section className={styles.card} aria-label="Parameter summary">
      <ExperimentContext context={context} />
      <AnalysisSetup key={id} settings={edit.analysis} plan={plan} recorded={recorded?.id === id ? recorded.data : undefined}
        disabled={busy}
        onChange={(analysis) => change((current) => ({ ...current, analysis }))} />
    </section>
    {(error || catalog.error) && <p className="notice bad" role="alert">{error || catalog.error}</p>}
    {notice && <p className="notice" role="status">{notice.text}{notice.batch && <> <Link to={"/live?batchId=" + notice.batch}>Open batch</Link></>}</p>}
    <div className={styles.comparisonPanes}>
      <section className={styles.card}>
        <h2>Coverage plan</h2>
        <BatchFields value={edit.editor.fields} disabled={busy} catalog={catalog} comparison
          update={(update) => change((current) => ({ ...current, editor: { ...current.editor, fields: update(current.editor.fields) } }))} />
        {!!Object.keys(resolved?.unsupported ?? {}).length && <details>
          <summary>Unsupported combinations</summary>
          <ul>{Object.entries(resolved?.unsupported ?? {}).map(([reason, count]) => <li key={reason}>{reason} ({count})</li>)}</ul>
        </details>}
      </section>
      <section className={styles.card}>
        <div className={styles.heading}>
          <h2>Matching runs</h2>
          <button type="button" className="secondary" disabled={busy} onClick={() => setPanel("picker")}>Add runs or batches</button>
        </div>
        <div className={styles.controls}>
          <label className={styles.check}><input type="checkbox" checked={!!edit.sources.excludeSkills} disabled={busy}
            onChange={(event) => updateSources({ ...edit.sources, excludeSkills: event.target.checked })} />
            Exclude runs with skills</label>
          <label className={styles.check}><input type="checkbox" checked={!!edit.sources.excludeMcp} disabled={busy}
            onChange={(event) => updateSources({ ...edit.sources, excludeMcp: event.target.checked })} />
            Exclude runs with MCP</label>
        </div>
        {(previewError || coverageError) && <p role="alert" className="notice bad">{previewError || coverageError}</p>}
        {(!plan || !value || !rows.some((row) => row.available.length || row.selected.length || row.pending.length)) &&
          <p className="hint">{pendingPlan || (plan && !value) ? "Checking for matching runs…"
            : plan ? "No matching runs in the dataset." : "Select parameters to find matching runs."}</p>}
        <div className={styles.list}>
          {rows.filter((row) => row.available.length || row.selected.length || row.pending.length).map((row) =>
            <MatchBundle key={row.configuration.id} row={row} checked={!omittedMatches.has(row.configuration.id)}
              busy={busy} runs={runs} change={() => changeGroup("omittedMatches", row.configuration.id)} />)}
        </div>
        <button type="button" className="secondary" disabled={busy} onClick={() => {
          setPanel("runs");
          void refreshLists().catch((failure) => setError(String(failure)));
        }}>Selected runs ({counts})</button>
      </section>
    </div>
    <section className={styles.card}>
      <div className={styles.heading}><h2>Missing runs</h2>{plan && <span className="hint">Target {plan.request.repetitions} per combination</span>}</div>
      {missing.length === 0 && <p className="hint">{pendingPlan || (plan && !value) ? "Calculating missing runs…"
        : plan ? "All combinations are covered or queued." : "Select parameters to calculate missing runs."}</p>}
      <div className={styles.list}>{missing.map((row) => <label className={styles.bundle} key={row.configuration.id}>
        <input type="checkbox" checked={!omittedMissing.has(row.configuration.id)} disabled={busy || Boolean(row.blocker)}
          onChange={() => changeGroup("omittedMissing", row.configuration.id)} />
        <span><strong>{configurationTitle(row.configuration)}</strong>
          {row.blocker && <small>Launch blocked · {row.blocker}</small>}</span>
        <b>{row.count} missing</b>
      </label>)}</div>
      <div className={styles.actions}>
        <button type="button" disabled={busy || !queueCount} onClick={() => void launch()}>Launch missing runs</button>
        {queueCount > 0 && <span className="hint">{queueCount} selected to launch</span>}
        {queueCount > 0 && value?.estimates && <EstimateSummary estimate={projected} />}
      </div>
    </section>
    <div className={styles.actions}>
      <button type="button" className="secondary" disabled={busy || checkingMatches || !edit.name.trim()} onClick={() => void save()}>Save comparison</button>
      <span role="status" className="hint">{saving ? "Saving…" : checkingMatches ? "Checking matching runs…" : !edit.name.trim() ? "Enter a title to turn on autosave"
        : dirty ? "Unsaved changes" : "Saved"}</span>
    </div>
    {panel && <ContextPanel title={panel === "picker" ? "Add runs or batches" : "Selected runs"} close={() => setPanel(undefined)}>
      {panel === "picker" ? <EvidencePicker initialTab="Runs" draft={draft} runs={runs} batches={batches} parameterExcluded={parameterExcluded}
        update={updateSources} close={() => setPanel(undefined)} /> :
        <SelectedRuns draft={draft} evidence={currentEvidence} runs={runs} batches={batches} busy={busy} parameterExcluded={parameterExcluded}
          update={updateSources} open={() => setPanel("picker")} />}
    </ContextPanel>}
  </div>;
}

function MatchBundle({ row, checked, busy, runs, change }: {
  row: CoverageRow; checked: boolean; busy: boolean; runs: RunIndex; change: () => void;
}) {
  const ids = [...row.selected, ...row.available, ...row.pending];
  const linked = row.selected.length + row.pending.length;
  return <div className={styles.matchBundle}>
    <label className={styles.bundle}>
      <input type="checkbox" checked={row.available.length ? checked : true} disabled={busy || !row.available.length} onChange={change} />
      <span><strong>{configurationTitle(row.configuration)}</strong>
        {!!linked && <small>{linked} already linked{row.pending.length ? " · " + row.pending.length + " queued or running" : ""}</small>}
        {!!row.contextDifferences?.length && <small>{row.contextDifferences.length} with different or incomplete provenance</small>}</span>
      <b>{row.selected.length + row.available.length} {row.selected.length + row.available.length === 1 ? "run" : "runs"}</b>
    </label>
    {!!ids.length && <details><summary>View runs</summary>
      <div className={styles.list}>{ids.map((id) => <RunLine key={id} id={id} runs={runs} />)}</div>
    </details>}
  </div>;
}

function currentContext(editor: Editor, catalog: ReturnType<typeof useBatchCatalog>): ContextSummary {
  const { fields } = editor;
  const values = [
    { label: "Task", values: fields.taskIds.map((id) => catalog.tasks.find((item) => item.id === id)?.title ?? id) },
    { label: "Language", values: fields.languages.map((id) => catalog.languages.find((item) => item.id === id)?.label
      ?? ({ java: "Java", python: "Python", typescript: "TypeScript" }[id] ?? id)) },
    { label: "Coding agent", values: fields.agents.map((id) => catalog.agents.find((item) => item.agent === id)?.displayName ?? id) },
    { label: "Model", values: fields.agents.flatMap((id) => (fields.agentModels[id] ?? [""]).map((model) => model || "Agent default")) },
    { label: "Skill", values: fields.languages.flatMap((id) => (fields.languageSkills[id] ?? ["without"]).map((skillId) =>
      catalog.skills.find((group) => group.id === id)?.skills.find((skill) => skill.id === skillId)?.name
      ?? (skillId === "without" ? "Without a skill" : skillId))) },
    { label: "MCP", values: fields.languages.flatMap((id) => (fields.languageMcp?.[id] ?? [""]).map((name) => name || "Without MCP")) },
    { label: "Tooling profile", values: fields.toolingProfiles }
  ].map(({ label, values }) => ({ label, values: [...new Set(values)] }));
  return { fixed: values.filter((entry) => entry.values.length === 1),
    varying: values.filter((entry) => entry.values.length > 1), incomplete: [] };
}

function ContextPanel({ title, children, close }: { title: string; children: ReactNode; close: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const element = dialog.current;
    element?.showModal();
    return () => element?.close();
  }, []);
  return <dialog ref={dialog} className={styles.dialog} aria-labelledby="builder-panel-title" onCancel={(event) => {
    event.preventDefault();
    close();
  }}>
    <div className={styles.panelHead}>
      <h2 id="builder-panel-title">{title}</h2><button type="button" className="secondary compact" onClick={close}>Close</button>
    </div>
    <div className={styles.panelBody}>{children}</div>
  </dialog>;
}
