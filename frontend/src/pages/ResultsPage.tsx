import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { comparisonTitle, getJson, type ExperimentRow } from "../api";
import ComparisonWorkspace from "./ComparisonWorkspace";

export default function ResultsPage() {
  const { comparisonId } = useParams();
  if (!comparisonId) {
    return <ExperimentList />;
  }
  return <ComparisonWorkspace comparisonId={comparisonId} />;
}

function ExperimentList() {
  const [experiments, setExperiments] = useState<ExperimentRow[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    getJson<ExperimentRow[]>("/api/comparisons?includeArchived=true")
      .then(setExperiments)
      .catch((e) => setError(e instanceof Error ? e.message : String(e)));
  }, []);
  const favorites = experiments.filter((item) => item.favorite && !item.archived);
  const active = experiments.filter((item) => !item.favorite && !item.archived);
  const archived = experiments.filter((item) => item.archived);

  return (
    <div>
      <h1>Comparisons</h1>
      <p className="lede">
        A comparison is the set of runs you score together. Open one to run stratified analysis —
        adjusted estimates control for unbalanced agents, languages, and tasks.
      </p>
      {error && <div className="notice">{error}</div>}
      {experiments.length === 0 ? (
        <div className="card">
          <p className="lede" style={{ margin: 0 }}>
            No comparisons yet. Select runs on the <Link to="/runs">Runs</Link> page or a whole batch on{" "}
            <Link to="/batches">Batches</Link>, then add them to a comparison.
          </p>
        </div>
      ) : (
        <div className="comparison-groups">
          {favorites.length > 0 && <section aria-labelledby="favorite-comparisons">
            <h2 id="favorite-comparisons">Favorites</h2>
            <ComparisonCards experiments={favorites} />
          </section>}
          {active.length > 0 && <section aria-labelledby="active-comparisons">
            <h2 id="active-comparisons">Comparisons</h2>
            <ComparisonCards experiments={active} />
          </section>}
          {archived.length > 0 && <details className="archived-comparisons">
            <summary>Archived comparisons ({archived.length})</summary>
            <ComparisonCards experiments={archived} />
          </details>}
        </div>
      )}
    </div>
  );
}

function ComparisonCards({ experiments }: { experiments: ExperimentRow[] }) {
  return (
    <div className="comparison-card-grid">
      {experiments.map((experiment) => (
        <Link key={experiment.id} to={`/results/${experiment.id}`} className="card experiment-card">
          <h2>{comparisonTitle(experiment)}</h2>
          <div className="metric">{Number(experiment.run_count ?? 0)}<small>runs included</small></div>
          <p className="lede" style={{ margin: "8px 0 12px" }}>{formatDate(experiment.created_at)}</p>
          {experiment.description ? <p style={{ margin: "0 0 12px" }}>{experiment.description}</p> : null}
          <p className="lede" style={{ margin: "0 0 12px" }}>{experiment.summary}</p>
          <div className="row" style={{ gap: 8 }}>
            <span className={`badge ${badge(experiment.status)}`}>{experimentStatus(experiment.status)}</span>
            <span className="split" style={{ margin: 0 }}>
              {Number(experiment.successes ?? 0)} passed
              {Number(experiment.invalid_runs ?? 0) > 0 ? ` · ${experiment.invalid_runs} invalid` : ""}
            </span>
          </div>
        </Link>
      ))}
    </div>
  );
}

function formatDate(value?: string): string {
  if (!value) return "";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString();
}

function experimentStatus(status: string): string {
  if (status === "open") return "Comparison";
  if (status === "succeeded") return "Finished";
  return status.replaceAll("_", " ");
}

function badge(status: string): string {
  if (status === "succeeded") return "ok";
  if (status === "failed" || status === "infrastructure_error" || status === "timed_out" || status === "cancelled" || status === "skipped") return "bad";
  return "warn";
}
