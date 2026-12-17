import { useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import EstimateSummary, { type WorkEstimate } from "../components/EstimateSummary";
import { postJson } from "../api";
import ExperimentContext, { type ContextSummary } from "../components/ExperimentContext";
import { useBatchCatalog } from "../components/useBatchCatalog";
import BatchFields, { initialLaunchFields, launchMatrix } from "./BatchFields";
import styles from "./SetupPage.module.css";

type Preview = {
  estimate?: WorkEstimate;
  plannedAttempts: number;
  validCombinations: number;
  excludedOptions: number;
  exclusions: Record<string, number>;
  repetitions: number;
  context: ContextSummary;
};

export default function SetupPage() {
  const navigate = useNavigate();
  const catalog = useBatchCatalog();
  const [fields, setFields] = useState(initialLaunchFields);
  const [name, setName] = useState("");
  const [preview, setPreview] = useState<{ key: string; result: Preview } | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  const { controlsValid, optionsReady, matrix } = launchMatrix(fields);
  const key = matrix && !catalog.loading && !catalog.error ? JSON.stringify(matrix) : "";
  const result = preview?.key === key ? preview.result : null;

  useEffect(() => {
    setError("");
    if (!key) return;
    let active = true;
    const timer = window.setTimeout(() => {
      postJson<Preview>("/api/experiments/plan", JSON.parse(key))
        .then((response) => { if (active) setPreview({ key, result: response }); })
        .catch((failure) => { if (active) setError(String(failure)); });
    }, 180);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [key]);

  async function launch() {
    if (!matrix || !result?.plannedAttempts || busy) return;
    setBusy(true);
    setError("");
    try {
      const started = await postJson<{ batchId: string }>("/api/experiments/run", {
        ...matrix, name: name.trim() || undefined
      });
      navigate("/live?batchId=" + started.batchId);
    } catch (failure) {
      setError(String(failure));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className={styles.page}>
      <h1>Launch batch</h1>
      {(error || catalog.error) && <p role="alert" className={styles.error}>{error || catalog.error}</p>}
      <form className={styles.form} onSubmit={(event) => { event.preventDefault(); void launch(); }}>
        <label className={styles.field} htmlFor="launch-batch-name">
          <span className={styles.label}>Batch name <small>Optional</small></span>
          <input id="launch-batch-name" className={styles.input} value={name}
            onChange={(event) => setName(event.target.value)} />
        </label>

        <BatchFields value={fields} update={setFields} catalog={catalog} />

        <section className={styles.section}>
          <h2>Experimental context</h2>
          {result ? <ExperimentContext context={result.context} /> :
            <p className={styles.hint}>{catalog.loading ? "Loading available settings…"
              : !controlsValid ? "Enter a positive whole number for each required execution control."
              : !optionsReady ? "Choose tasks, languages, skills, agents and models."
              : error || catalog.error ? "Preview unavailable." : "Calculating combinations…"}</p>}
          {!!result?.excludedOptions && <details className={styles.advanced}>
            <summary>{result.excludedOptions} excluded combinations</summary>
            <ul>{Object.entries(result.exclusions).map(([reason, count]) => <li key={reason}>{reason} ({count})</li>)}</ul>
          </details>}
        </section>
        <div className={styles.actions}>
          {result?.estimate && result.plannedAttempts > 0 && <EstimateSummary estimate={result.estimate} />}
          {result && <span className={styles.hint}>
            {result.validCombinations} {result.validCombinations === 1 ? "combination" : "combinations"} × {result.repetitions}{" "}
            {result.repetitions === 1 ? "repetition" : "repetitions"}
          </span>}
          <button type="submit" className={styles.launch} disabled={busy || !result?.plannedAttempts}>
            {busy ? "Launching…" : result?.plannedAttempts ? "Launch " + result.plannedAttempts
              + (result.plannedAttempts === 1 ? " run" : " runs") : "Launch batch"}
          </button>
        </div>
      </form>
    </div>
  );
}
