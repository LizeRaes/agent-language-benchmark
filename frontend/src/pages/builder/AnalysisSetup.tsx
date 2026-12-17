import { useState } from "react";
import {
  automaticVersionPooling, chartAxes, inferVariables, levelsFor, plannedInputs, versionParameters, versionPoolingField,
  type AnalysisSettings, type OverviewData, type VersionParameter
} from "../../comparison/overview";
import type { Plan } from "./model";
import styles from "./Builder.module.css";

type Props = {
  settings?: AnalysisSettings;
  plan: Plan | null;
  recorded?: OverviewData;
  disabled: boolean;
  onChange: (settings: AnalysisSettings) => void;
};

const poolingLabels = { agentVersion: "Pool CLI patch versions", jdk: "Pool JDK versions by major release" };
const versionLabels = { agentVersion: "Custom CLI pools", jdk: "Custom JDK pools" };

export default function AnalysisSetup({ settings = {}, plan, recorded, disabled, onChange }: Props) {
  const observed = recorded ? chartAxes(recorded) : [];
  const planned = plannedInputs.filter(({ field }) =>
    new Set(plan?.configurations.map(({ parameters }) => parameters[field] ?? null)).size > 1).map(({ id }) => id);
  const automatic = planned.length ? planned : inferVariables(observed);
  const selected = settings.variables ?? automatic;
  const options = [...new Map([...plannedInputs, ...observed].map((parameter) => [parameter.id, parameter])).values()];
  const [picked, setPicked] = useState<Partial<Record<VersionParameter, string[]>>>({});

  function setVariables(variables: string[] | null) {
    onChange({ ...settings, variables });
  }

  function setGroups(parameter: VersionParameter, groups: { members: string[] }[]) {
    onChange({ ...settings, versionGroups: { ...settings.versionGroups, [parameter]: groups } });
  }

  return <section id="analysis-setup" className={styles.analysisSetup} aria-labelledby="analysis-setup-title">
    <h2 id="analysis-setup-title">Analysis setup</h2>
    <fieldset disabled={disabled} className={styles.analysisFields}>
      <div>
        <h3>Variables of interest</h3>
        <p className="hint">The heatmap uses these inputs first, then fills any open axis from other varying inputs.</p>
        <div className={styles.analysisOptions}>
          {options.map(({ id, label }) => <label key={id}><input type="checkbox" checked={selected.includes(id)}
            onChange={(event) => setVariables(event.target.checked ? [...selected, id] : selected.filter((item) => item !== id))} />
            {label}</label>)}
        </div>
        <button type="button" className="secondary compact" disabled={settings.variables == null}
          onClick={() => setVariables(null)}>Infer from plan</button>
      </div>
      <div>
        <h3>Version pooling</h3>
        <div className={styles.versionPooling}>
          {versionParameters.map((parameter) => {
            const levels = levelsFor(recorded?.runs ?? [], parameter);
            const names = new Map(levels.map(({ key, label }) => [
              key, parameter === "agentVersion" ? key.split(":", 1)[0] + " · " + label : label
            ]));
            const groups = settings.versionGroups?.[parameter] ?? [];
            const assigned = new Set(groups.flatMap(({ members }) => members));
            const pending = (picked[parameter] ?? []).filter((key) => names.has(key) && !assigned.has(key));
            const sameAgent = parameter === "jdk" || new Set(pending.map((value) => value.split(":", 1)[0])).size <= 1;
            return <div key={parameter}>
              <label className={styles.analysisToggle}><input type="checkbox" checked={automaticVersionPooling(settings, parameter)}
                onChange={(event) => onChange({ ...settings, [versionPoolingField[parameter]]: event.target.checked })} />
                {poolingLabels[parameter]}
              </label>
              {(levels.length > 1 || groups.length > 0) && <details className={styles.details}>
                <summary>{versionLabels[parameter]}</summary>
                <div className={styles.analysisOptions}>
                  {levels.filter(({ key }) => !assigned.has(key)).map(({ key }) => <label key={key}>
                    <input type="checkbox" checked={pending.includes(key)} onChange={(event) => setPicked({
                      ...picked, [parameter]: event.target.checked ? [...pending, key] : pending.filter((item) => item !== key)
                    })} />{names.get(key)}
                  </label>)}
                </div>
                <button type="button" className="secondary compact" disabled={pending.length < 2 || !sameAgent} onClick={() => {
                  setGroups(parameter, [...groups, { members: pending }]);
                  setPicked({ ...picked, [parameter]: [] });
                }}>Pool selected versions</button>
                {!sameAgent && <p className="hint">Select versions of the same coding agent.</p>}
                {!!groups.length && <ul>{groups.map(({ members }, index) => <li key={JSON.stringify(members)}>
                  {members.map((key) => names.get(key) ?? key).join(", ")}{" "}
                  <button type="button" className="secondary compact" onClick={() => setGroups(parameter,
                    groups.filter((_, position) => position !== index))}>Remove pool</button>
                </li>)}</ul>}
              </details>}
            </div>;
          })}
        </div>
      </div>
    </fieldset>
  </section>;
}
