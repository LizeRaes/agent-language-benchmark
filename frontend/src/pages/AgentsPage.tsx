import { useEffect, useState } from "react";
import {
  getJson,
  postJson,
  putJson,
  type AgentConfig,
  type AgentPricing,
  type AgentStatus,
  type AgentTestResult,
  type AgentUpdateResult,
  type PriceQuote
} from "../api";

export default function AgentsPage() {
  const [agents, setAgents] = useState<AgentStatus[]>([]);
  const [selected, setSelected] = useState<string | null>(null);
  const [config, setConfig] = useState<AgentConfig | null>(null);
  const [form, setForm] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [tests, setTests] = useState<Record<string, AgentTestResult | "running">>({});
  const [update, setUpdate] = useState<AgentUpdateResult | null>(null);
  const [saved, setSaved] = useState(false);
  const [pricingNote, setPricingNote] = useState<string | null>(null);

  function refreshStatus(full = false) {
    getJson<AgentStatus[]>(full ? "/api/agents/status?full=true" : "/api/agents/status")
      .then((rows) => {
        setAgents(rows);
        setSelected((current) => current ?? rows[0]?.agent ?? null);
      })
      .catch((e) => setError(e instanceof Error ? e.message : String(e)));
  }

  useEffect(() => {
    refreshStatus();
  }, []);

  useEffect(() => {
    if (!selected) return;
    setError(null);
    setUpdate(null);
    setSaved(false);
    setPricingNote(null);
    getJson<AgentConfig>(`/api/agents/${selected}/config`)
      .then((next) => {
        setConfig(next);
        setForm({ ...next.defaultSettings, ...next.settings });
      })
      .catch((e) => setError(e instanceof Error ? e.message : String(e)));
  }, [selected]);

  const selectedAgent = agents.find((agent) => agent.agent === selected)
    ?? (config && config.status.agent === selected ? config.status : null);
  const selectedConfig = config && config.status.agent === selected ? config : null;

  async function loadConfig(path: string, method: "refresh" | "save" | "models" | "pricing") {
    setBusy(method);
    setError(null);
    try {
      const next = method === "save"
        ? await putJson<AgentConfig>(path, form)
        : await postJson<AgentConfig>(path);
      setConfig(next);
      if (method !== "pricing") {
        setForm({ ...next.defaultSettings, ...next.settings });
      }
      if (method === "save") {
        setSaved(true);
        window.setTimeout(() => setSaved(false), 1500);
      }
      if (method === "pricing") {
        const asOf = next.pricing?.asOf;
        setPricingNote(asOf
          ? `CLI model list refreshed. List prices are still the table transcribed on ${asOf} from the official pages below.`
          : "CLI model list refreshed.");
      }
      refreshStatus();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(null);
    }
  }

  async function testAgent(id: string) {
    setTests((current) => ({ ...current, [id]: "running" }));
    try {
      const result = await postJson<AgentTestResult>(`/api/agents/${id}/test`);
      setTests((current) => ({ ...current, [id]: result }));
      refreshStatus();
    } catch (e) {
      setTests((current) => ({
        ...current,
        [id]: {
          agent: id,
          ok: false,
          outcome: "failed",
          message: e instanceof Error ? e.message : String(e),
          output: "",
          durationMs: 0
        }
      }));
    }
  }

  async function checkUpdates() {
    if (!selected) return;
    setBusy("update");
    setError(null);
    try {
      setUpdate(await postJson<AgentUpdateResult>(`/api/agents/${selected}/update`));
      refreshStatus();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(null);
    }
  }

  const allEnv = Array.from(new Set(
    agents.flatMap((agent) => (agent.guide?.envVars || []).map((env) => env.name))
  ));

  return (
    <div>
      <h1>Agents</h1>
      <p className="lede">
        Configure the CLI each benchmark run will invoke: model, permissions, verbosity, checker, skills, and extra flags.
        Saved values apply when a launch leaves the model field blank. Install and authenticate here too.
      </p>
      {error && <div className="notice">{error}</div>}
      <div className="workspace-layout">
        <div className="card">
          <h2>Installed CLIs</h2>
          <div className="task-list">
            {agents.map((agent) => (
              <button
                key={agent.agent}
                className={`task-pick ${agent.agent === selected ? "active" : ""}`}
                onClick={() => setSelected(agent.agent)}
              >
                <strong>{agent.displayName}</strong>
                <span className={`badge ${badge(agent.readiness)}`}>{label(agent.readiness)}</span>
                <div className="split">{agent.version || agent.executable || "not found"}</div>
              </button>
            ))}
          </div>
        </div>
        <div className="card">
          {!selectedAgent ? (
            <p className="lede">{agents.length === 0 ? "Loading agents…" : "Select an agent."}</p>
          ) : (
            <>
              <div className="agent-head">
                <h2>
                  {selectedAgent.displayName}{" "}
                  <span className={`badge ${badge(selectedAgent.readiness)}`}>{label(selectedAgent.readiness)}</span>
                </h2>
                <div className="row">
                  <button onClick={() => testAgent(selectedAgent.agent)} disabled={tests[selectedAgent.agent] === "running"}>
                    {tests[selectedAgent.agent] === "running" ? "Testing…" : "Live test"}
                  </button>
                  <button className="secondary" onClick={() => refreshStatus(true)}>Recheck status</button>
                </div>
              </div>
              <p>{selectedAgent.message}</p>
              <p className="lede">
                Executable: {selectedAgent.executable || "not found"}
                {selectedAgent.version ? ` · ${selectedAgent.version}` : ""}
              </p>
              {selectedAgent.readiness !== "installed_authenticated" && selectedAgent.guide ? (
                <div className="notice" style={{ marginBottom: 16 }}>
                  <strong>Authenticate this agent</strong>
                  <p className="lede" style={{ margin: "8px 0" }}>
                    {selectedAgent.agent === "codex" ? (
                      <>
                        If both API key variables are unset, run <code>codex login status</code>.
                        If you’re signed out, run <code>codex login</code> and sign in with ChatGPT in your browser.
                        Then click Live test.
                      </>
                    ) : (
                      <>
                        Set the key in the dashboard’s environment or in the repo’s <code>.env</code>, or sign in with the CLI.
                        Then click Live test.
                      </>
                    )}
                  </p>
                  {(selectedAgent.guide.installCommands || []).map((command) => (
                    <CopyBlock key={command} text={command} />
                  ))}
                  {selectedAgent.guide.loginCommand ? <CopyBlock text={selectedAgent.guide.loginCommand} /> : null}
                  {(selectedAgent.guide.envVars || []).map((env) => (
                    <p className="lede" key={env.name} style={{ margin: "6px 0" }}><code>{env.name}</code> — {env.note}</p>
                  ))}
                  {selectedAgent.setupInstructions ? <pre className="setup">{selectedAgent.setupInstructions}</pre> : null}
                </div>
              ) : null}
              {(() => {
                const result = tests[selectedAgent.agent];
                if (!result || result === "running") return null;
                return (
                  <div className={`notice ${result.ok ? "ok" : "bad"}`}>
                    <strong>{result.ok ? "Passed" : "Failed"}</strong>
                    {" — "}{result.message}
                    {result.output ? <pre className="setup" style={{ marginTop: 8 }}>{result.output}</pre> : null}
                  </div>
                );
              })()}

              {!selectedConfig ? (
                <p className="lede">Loading settings…</p>
              ) : (
              <>
              <div className="guide-label">Model</div>
              <p className="lede" style={{ marginBottom: 8 }}>{selectedConfig.models.note}</p>
              <label>
                Default model
                <ModelField
                  value={form.model ?? ""}
                  options={modelOptions(selectedConfig)}
                  onChange={(value) => setForm((current) => ({ ...current, model: value }))}
                />
              </label>
              <div className="row" style={{ marginTop: 10 }}>
                <button className="secondary" disabled={busy !== null} onClick={() => loadConfig(`/api/agents/${selected}/models`, "models")}>
                  {busy === "models" ? "Querying CLI…" : "Refresh models"}
                </button>
                <button className="secondary" disabled={busy !== null} onClick={checkUpdates}>
                  {busy === "update" ? "Checking…" : "Check for updates"}
                </button>
              </div>
              {selectedConfig.models.command ? <p className="split">Queried with <code>{selectedConfig.models.command}</code></p> : null}
              {selectedConfig.models.output ? <pre className="setup">{selectedConfig.models.output}</pre> : null}
              <SelectedRates
                pricing={selectedConfig.pricing}
                selectedModel={form.model ?? ""}
              />
              {update && (
                <div className={`notice ${update.ok ? "ok" : ""}`}>
                  <strong>{update.command || "Update"}</strong>
                  <div>{update.message}</div>
                  {update.output ? <pre className="setup" style={{ marginTop: 8 }}>{update.output}</pre> : null}
                </div>
              )}
              {selectedConfig.updateCommandHint && !selectedConfig.updateSupported ? (
                <p className="lede">This CLI has no update subcommand. Installer: <code>{selectedConfig.updateCommandHint}</code></p>
              ) : null}

              <div className="guide-label">Run parameters</div>
              <div className="param-grid">
                {selectedConfig.parameters.filter((parameter) => parameter.id !== "model").map((parameter) => (
                  <label key={parameter.id} className={parameter.type === "textarea" || parameter.type === "text" ? "span-2" : ""}>
                    {parameter.label}
                    {parameter.type === "checkbox" ? (
                      <span className="check-line">
                        <input
                          type="checkbox"
                          checked={form[parameter.id] === "true"}
                          onChange={(e) => setForm((current) => ({ ...current, [parameter.id]: e.target.checked ? "true" : "false" }))}
                        />
                        <span>{parameter.description}</span>
                      </span>
                    ) : parameter.type === "select" ? (
                      <>
                        <select
                          value={form[parameter.id] ?? ""}
                          onChange={(e) => setForm((current) => ({ ...current, [parameter.id]: e.target.value }))}
                        >
                          {parameter.options.map((option) => (
                            <option key={option || "default"} value={option}>{option || "CLI default"}</option>
                          ))}
                        </select>
                        <span className="hint">{parameter.description}</span>
                      </>
                    ) : (
                      <>
                        {parameter.type === "textarea" ? (
                          <textarea
                            value={form[parameter.id] ?? ""}
                            onChange={(e) => setForm((current) => ({ ...current, [parameter.id]: e.target.value }))}
                          />
                        ) : (
                          <input
                            value={form[parameter.id] ?? ""}
                            onChange={(e) => setForm((current) => ({ ...current, [parameter.id]: e.target.value }))}
                          />
                        )}
                        <span className="hint">{parameter.description}</span>
                      </>
                    )}
                  </label>
                ))}
              </div>
              <div className="row" style={{ marginTop: 14 }}>
                <button disabled={busy !== null} onClick={() => selected && loadConfig(`/api/agents/${selected}/settings`, "save")}>
                  {busy === "save" ? "Saving…" : saved ? "Saved" : "Save settings"}
                </button>
              </div>
              <PricingSources
                pricing={selectedConfig.pricing}
                selectedModel={form.model ?? ""}
                note={pricingNote}
                busy={busy === "pricing"}
                onUpdate={() => selected && loadConfig(`/api/agents/${selected}/models`, "pricing")}
              />
              </>
              )}

              {selectedAgent.guide && (
                <details className="launch-more" style={{ marginTop: 18 }}>
                  <summary>Install and authenticate</summary>
                  <div className="guide-label">Install</div>
                  {(selectedAgent.guide.installCommands || []).map((command) => (
                    <CopyBlock key={command} text={command} />
                  ))}
                  {selectedAgent.guide.loginCommand && (
                    <>
                      <div className="guide-label">Sign in (optional if you use an API key)</div>
                      <CopyBlock text={selectedAgent.guide.loginCommand} />
                    </>
                  )}
                  {(selectedAgent.guide.envVars || []).length > 0 && (
                    <>
                      <div className="guide-label">Environment</div>
                      {(selectedAgent.guide.envVars || []).map((env) => (
                        <p className="lede" key={env.name}><code>{env.name}</code> — {env.note}</p>
                      ))}
                    </>
                  )}
                  {selectedAgent.guide.notes && <p className="lede">{selectedAgent.guide.notes}</p>}
                </details>
              )}
            </>
          )}
        </div>
      </div>
      {allEnv.length > 0 && (
        <div className="card" style={{ marginTop: 16 }}>
          <h2>Environment variable names</h2>
          <p className="lede">Export these in the shell that starts the dashboard, or put them in <code>.env</code>. They are not entered in the dashboard.</p>
          <p className="lede">{allEnv.map((name) => <code key={name} style={{ marginRight: 12 }}>{name}</code>)}</p>
        </div>
      )}
    </div>
  );
}

function quoteFor(selected: string, pricing?: AgentPricing | null): PriceQuote | null {
  const quotes = pricing?.quotes ?? [];
  if (quotes.length === 0) return null;
  const id = selected.trim();
  const fallback = quotes.find((quote) => quote.defaultFallback)
    ?? quotes.find((quote) => quote.id === pricing?.fallbackModel)
    ?? null;
  if (!id || ["auto", "default", "cli default", "unknown"].includes(id.toLowerCase())) {
    return fallback;
  }
  const exact = quotes.find((quote) => quote.id.toLowerCase() === id.toLowerCase());
  if (exact) return exact;
  const ranked = [...quotes].sort((a, b) => b.id.length - a.id.length);
  return ranked.find((quote) => {
    const q = quote.id.toLowerCase();
    const s = id.toLowerCase();
    return s.includes(q) || q.includes(s);
  }) ?? null;
}

function formatRate(usdPerM: number): string {
  const digits = Number.isInteger(usdPerM * 100) ? 2 : 3;
  return `$${usdPerM.toFixed(digits)} / 1M`;
}

function rateRows(quote: PriceQuote): Array<{ label: string; rate: number; hint: string }> {
  return [
    { label: "Uncached input", rate: quote.inputUsdPerMTok, hint: "Prompt tokens not served from cache" },
    { label: "Cache write", rate: quote.cacheWriteUsdPerMTok, hint: quote.cacheWriteUsdPerMTok !== quote.inputUsdPerMTok
      ? "First-time cache creation (Anthropic writes at 1.25× input)"
      : "First-time cache creation (same as input on this provider)" },
    { label: "Cache read", rate: quote.cachedUsdPerMTok, hint: "Cached input / cache hits" },
    { label: "Output", rate: quote.outputUsdPerMTok, hint: "Completion tokens" },
    { label: "Reasoning", rate: quote.reasoningUsdPerMTok, hint: "Extra reasoning tokens when the CLI reports them separately; otherwise same as output" }
  ];
}

function SelectedRates({
  pricing,
  selectedModel
}: {
  pricing?: AgentPricing | null;
  selectedModel: string;
}) {
  const quote = quoteFor(selectedModel, pricing);
  const blank = !selectedModel.trim() || ["auto", "default"].includes(selectedModel.trim().toLowerCase());
  return (
    <div className="price-card">
      <div className="guide-label" style={{ marginTop: 0 }}>How this model is priced</div>
      {!quote ? (
        <p className="lede">
          {selectedModel.trim()
            ? <>No published API rate for <code>{selectedModel.trim()}</code>. Cost heatmap cells stay — until this id is in the price book.</>
            : "No published rates for this CLI."}
        </p>
      ) : (
        <>
          <p className="price-meta">
            {blank
              ? <>CLI default / Auto → priced as <code>{quote.id}</code> until the CLI reports a snapshot.</>
              : <>Selected <code>{selectedModel.trim()}</code> → table row <code>{quote.id}</code>.</>}
            {" "}Rates are USD per million tokens, list price, not an invoice.
          </p>
          <table className="rate-table">
            <thead>
              <tr>
                <th>Token class</th>
                <th>List price</th>
                <th>Used for</th>
              </tr>
            </thead>
            <tbody>
              {rateRows(quote).map((row) => (
                <tr key={row.label}>
                  <td>{row.label}</td>
                  <td className="rate-num">{formatRate(row.rate)}</td>
                  <td className="split">{row.hint}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </div>
  );
}

function PricingSources({
  pricing,
  selectedModel,
  note,
  busy,
  onUpdate
}: {
  pricing?: AgentPricing | null;
  selectedModel: string;
  note: string | null;
  busy: boolean;
  onUpdate: () => void;
}) {
  const quotes = pricing?.quotes ?? [];
  const active = quoteFor(selectedModel, pricing);
  if (!pricing) return null;
  return (
    <div className="price-card" style={{ marginTop: 18 }}>
      <div className="guide-label" style={{ marginTop: 0 }}>List prices</div>
      {pricing.notes ? <p className="lede">{pricing.notes}</p> : null}
      {quotes.length > 0 ? (
        <table className="rate-table">
          <thead>
            <tr>
              <th>Model</th>
              <th>Input</th>
              <th>Cache write</th>
              <th>Cache read</th>
              <th>Output</th>
              <th>Reasoning</th>
            </tr>
          </thead>
          <tbody>
            {quotes.map((quote) => (
              <tr key={quote.id} className={active?.id === quote.id ? "quote-row active" : "quote-row"}>
                <td>
                  <code>{quote.id}</code>
                  {quote.defaultFallback ? <span className="badge" style={{ marginLeft: 6 }}>fallback</span> : null}
                </td>
                <td className="rate-num">{formatRate(quote.inputUsdPerMTok)}</td>
                <td className="rate-num">{formatRate(quote.cacheWriteUsdPerMTok)}</td>
                <td className="rate-num">{formatRate(quote.cachedUsdPerMTok)}</td>
                <td className="rate-num">{formatRate(quote.outputUsdPerMTok)}</td>
                <td className="rate-num">{formatRate(quote.reasoningUsdPerMTok)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : null}
      <div className="price-sources">
        {(pricing.sources ?? []).map((source) => (
          <a key={source.url} href={source.url} target="_blank" rel="noreferrer">{source.label}</a>
        ))}
      </div>
      <p className="split">
        Transcribed into ALB on {pricing.asOf} ({pricing.tableVersion}). Not fetched live from the provider — not an invoice or a subscription bill.
      </p>
      {note ? <div className="notice ok" style={{ marginTop: 10 }}>{note}</div> : null}
      <div className="row" style={{ marginTop: 10 }}>
        <button className="secondary" disabled={busy} onClick={onUpdate}>
          {busy ? "Updating…" : "Update info"}
        </button>
      </div>
    </div>
  );
}

function modelOptions(config: AgentConfig): string[] {
  const values = new Set<string>();
  for (const value of config.parameters.find((parameter) => parameter.id === "model")?.options ?? []) {
    if (value) values.add(value);
  }
  for (const value of config.models.models ?? []) {
    if (value) values.add(value);
  }
  const current = config.settings.model || config.defaultSettings.model;
  if (current) values.add(current);
  return [...values];
}

function ModelField({
  value,
  options,
  onChange
}: {
  value: string;
  options: string[];
  onChange: (value: string) => void;
}) {
  const listed = options.includes(value);
  return (
    <div className="model-field">
      <select
        value={listed ? value : value ? "__custom__" : ""}
        onChange={(e) => onChange(e.target.value === "__custom__" ? "" : e.target.value)}
      >
        <option value="">CLI default</option>
        {options.map((option) => (
          <option key={option} value={option}>{option}</option>
        ))}
        <option value="__custom__">Custom…</option>
      </select>
      <input
        value={value}
        placeholder="or type a full model id"
        onChange={(e) => onChange(e.target.value)}
      />
    </div>
  );
}

function CopyBlock({ text }: { text: string }) {
  const [copied, setCopied] = useState(false);
  async function copy() {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    } catch {
      setCopied(false);
    }
  }
  return (
    <div className="copy-row">
      <pre className="setup">{text}</pre>
      <button className="secondary" onClick={copy}>{copied ? "Copied" : "Copy"}</button>
    </div>
  );
}

function label(readiness: string): string {
  switch (readiness) {
    case "installed_authenticated": return "Validated";
    case "installed": return "Not validated";
    case "installed_auth_required": return "Installed but authentication required";
    case "not_installed": return "Not installed";
    default: return "Unsupported CLI version or configuration error";
  }
}

function badge(readiness: string): string {
  if (readiness === "installed_authenticated") return "ok";
  if (readiness === "not_installed") return "bad";
  return "warn";
}
