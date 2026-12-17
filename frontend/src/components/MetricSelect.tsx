import { metricOptions } from "../comparison/metricOptions";

export default function MetricSelect({ metrics, value, onChange, measuredPerformance }: {
  metrics: Parameters<typeof metricOptions>[0];
  value: string;
  onChange: (id: string) => void;
  measuredPerformance?: Set<string>;
}) {
  return <select className="metric-select" aria-label="Output metric" value={value}
    onChange={(event) => onChange(event.target.value)}>
    {metricOptions(metrics, measuredPerformance).map(({ id, name, category, highlighted }) =>
      <option key={id} value={id} className={highlighted ? "metric-highlight" : undefined}>
        <span className="metric-option-name">{name}</span><span className="metric-option-category"> ({category})</span>
      </option>)}
  </select>;
}
