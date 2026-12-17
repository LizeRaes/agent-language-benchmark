import type { ExperimentRow } from "../api";

export default function BatchOriginTag({ origin }: { origin: ExperimentRow["launch_origin"] }) {
  if (!origin) return null;
  const comparison = origin === "comparison_completion";
  return <span className={`badge ${comparison ? "busy" : "muted"}`}>
    {comparison ? "Comparison completion" : "User-launched"}
  </span>;
}
