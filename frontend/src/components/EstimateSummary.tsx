import { formatUsd } from "../api";

export type WorkEstimate = {
  costUsd: number;
  agentSeconds: number;
  assumedCost?: boolean;
  assumedTime?: boolean;
};

export function formatAgentTime(seconds?: number | null): string {
  if (seconds == null) return "—";
  const total = Math.round(seconds);
  if (total < 60) return `${total}s`;
  if (total < 3600) return `${Math.floor(total / 60)}m ${total % 60}s`;
  return `${Math.floor(total / 3600)}h ${Math.floor(total / 60) % 60}m`;
}

export default function EstimateSummary({ estimate }: { estimate: WorkEstimate }) {
  const assumptions = [
    estimate.assumedCost ? "cost" : "",
    estimate.assumedTime ? "time" : ""
  ].filter(Boolean);
  return <span className="hint">
    Est. total {formatUsd(estimate.costUsd)} · {formatAgentTime(estimate.agentSeconds)} agent time
    {assumptions.length > 0 && <small> · Uses starting assumptions for {assumptions.join(" and ")}</small>}
  </span>;
}
