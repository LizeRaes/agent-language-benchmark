import ParameterValue from "./ParameterValue";

export type ContextValue = {
  label: string;
  values: unknown[];
  incomplete?: boolean;
};

export type ContextSummary = {
  fixed: ContextValue[];
  varying: ContextValue[];
  incomplete: string[];
};

export default function ExperimentContext({ context, provenance = [], collapsedVaryingLabels }: {
  context: ContextSummary;
  provenance?: ContextValue[];
  collapsedVaryingLabels?: ReadonlySet<string>;
}) {
  const visible = context.varying.filter(({ label }) => !collapsedVaryingLabels?.has(label));
  const collapsed = context.varying.filter(({ label }) => collapsedVaryingLabels?.has(label));
  return (
    <div>
      <div className="experiment-context-columns">
        <ContextList title="Fixed parameters" entries={context.fixed} chips compact />
        <div>
          <h3>Varying parameters</h3>
          {(visible.length > 0 || collapsed.length === 0) && <ContextList entries={visible} chips />}
          {collapsed.length > 0 && (
            <details className="varying-parameter-details">
              <summary>More varying parameters</summary>
              <ContextList entries={collapsed} chips />
            </details>
          )}
        </div>
      </div>
      {context.incomplete.length > 0 && (
        <p className="hint">Incomplete recorded context · {context.incomplete.join(", ")}</p>
      )}
      {provenance.length > 0 && (
        <details>
          <summary>Provenance differences and missing values</summary>
          <ContextList entries={provenance} />
        </details>
      )}
    </div>
  );
}

function ContextList({ title, entries, chips, compact }: {
  title?: string; entries: ContextValue[]; chips?: boolean; compact?: boolean;
}) {
  return (
    <div>
      {title && <h3>{title}</h3>}
      {entries.length === 0 ? <p className="hint">None</p> : (
        <dl className={compact ? "fixed-context-list" : undefined}>
          {entries.map((entry) => (
            <div key={entry.label}>
              <dt>{entry.label}</dt>
              <dd>
                {entry.values.length === 0 ? "Unknown" : chips || entry.values.length > 1
                  ? entry.values.map((value, index) => <ParameterValue key={index} label={valueLabel(value)} />)
                  : valueLabel(entry.values[0])}
                {entry.incomplete && entry.values.length > 0 ? " · Some values unknown" : null}
              </dd>
            </div>
          ))}
        </dl>
      )}
    </div>
  );
}

function valueLabel(value: unknown): string {
  if (value && typeof value === "object") {
    return Object.entries(value).map(([key, setting]) => key + "=" + String(setting)).join(", ");
  }
  return String(value);
}
