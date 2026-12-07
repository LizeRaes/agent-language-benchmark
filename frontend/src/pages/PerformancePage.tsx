import { useSearchParams } from "react-router-dom";
import { PerformancePanel, PerformanceScopePicker, type PerfScope } from "./performance/PerformancePanel";

export default function PerformancePage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const batchIds = searchParams.getAll("batchId");
  const scope: PerfScope = {
    runId: searchParams.get("runId") || undefined,
    batchId: batchIds[0],
    batchIds: batchIds.length > 1 ? batchIds : undefined,
    comparisonId: searchParams.get("comparisonId") || undefined,
    runIds: searchParams.getAll("runIds")
  };
  const scoped = Boolean(scope.runId || scope.batchId || (scope.batchIds && scope.batchIds.length) || scope.comparisonId || (scope.runIds && scope.runIds.length));

  function pick(next: PerfScope) {
    const params = new URLSearchParams();
    if (next.runId) params.set("runId", next.runId);
    if (next.batchId) params.set("batchId", next.batchId);
    if (next.comparisonId) params.set("comparisonId", next.comparisonId);
    for (const id of next.runIds ?? []) params.append("runIds", id);
    setSearchParams(params);
  }

  return (
    <div>
      <h1>Performance</h1>
      <p className="lede">
        Measure stored programs after generation. Launch can still run a first harness; this tab is for reruns and different settings.
      </p>
      {!scoped && <PerformanceScopePicker onPick={pick} />}
      <PerformancePanel scope={scope} />
    </div>
  );
}
