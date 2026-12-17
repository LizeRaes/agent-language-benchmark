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

export default function ExperimentContext({ context, provenance = [] }: {
  context: ContextSummary;
  provenance?: ContextValue[];
}) {
  return (
    <div>
      <div className="experiment-context-columns">
        <ContextList title="Fixed parameters" entries={context.fixed} />
        <ContextList title="Varying parameters" entries={context.varying} />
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

function ContextList({ title, entries }: { title?: string; entries: ContextValue[] }) {
  return (
    <div>
      {title && <h3>{title}</h3>}
      {entries.length === 0 ? <p className="hint">None</p> : (
        <dl>
          {entries.map((entry) => (
            <div key={entry.label}>
              <dt>{entry.label}</dt>
              <dd>
                {entry.values.length > 1
                  ? entry.values.map((value, index) => <ParameterValue key={index} label={valueLabel(value)} />)
                  : entry.values.length === 1 ? valueLabel(entry.values[0]) : "Unknown"}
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
