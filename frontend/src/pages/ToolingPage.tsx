import { useEffect, useState, type Dispatch, type SetStateAction } from "react";
import { useSearchParams } from "react-router-dom";
import { deleteJson, getJson, postJson, putJson } from "../api";
import type { CatalogSkill, SkillLanguage } from "../components/useBatchCatalog";
import { modernizationSkillSource, needsModernizationImport } from "../components/skillSources";
import { type LanguageTooling, type McpServer, type Tool } from "../components/tooling";
import styles from "./ToolingPage.module.css";

const empty: LanguageTooling = { jdkVersions: [], mcpServers: [], tools: [] };
const emptyServer: McpServer = { name: "", transport: "jar", command: "", arguments: "", url: "", environment: "", tools: [], path: "/mcp" };
type JarCatalog = { directories: string[]; jars: string[] };
type ConnectionStatus = { url: string; managed: boolean; log?: string };
const emptyTool: Tool = { name: "", version: "" };

export default function ToolingPage() {
  const [params, setParams] = useSearchParams();
  const [languages, setLanguages] = useState<SkillLanguage[]>([]);
  const selected = languages.some((language) => language.id === params.get("language")) ? params.get("language")! : "java";
  const [stored, setStored] = useState<Record<string, LanguageTooling>>({});
  const [drafts, setDrafts] = useState<Record<string, LanguageTooling>>({});
  const [jarCatalog, setJarCatalog] = useState<JarCatalog>({ directories: [], jars: [] });
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState<string>();
  const [failed, setFailed] = useState<LanguageTooling>();
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    Promise.all([
      getJson<{ languages: SkillLanguage[] }>("/api/skills/setup"),
      getJson<Record<string, LanguageTooling>>("/api/tooling/settings"),
      getJson<JarCatalog>("/api/tooling/mcp/jars")
    ]).then(([catalog, settings, jars]) => {
      if (!active) return;
      setLanguages(catalog.languages);
      setStored(settings);
      setJarCatalog(jars);
    }).catch((failure) => {
      if (active) setError(message(failure));
    }).finally(() => {
      if (active) setLoading(false);
    });
    return () => { active = false; };
  }, []);

  const language = languages.find((item) => item.id === selected);
  const value = drafts[selected] ?? stored[selected] ?? empty;
  const changed = !!drafts[selected];

  useEffect(() => {
    if (saving) return;
    const pending = Object.entries(drafts).find(([, draft]) => draft !== failed && readyToSave(draft));
    if (!pending) return;
    const [languageId, draft] = pending;
    const timer = window.setTimeout(() => {
      setSaving(languageId);
      setError("");
      putJson<LanguageTooling>("/api/tooling/settings/" + languageId, draft).then((saved) => {
        setStored((current) => ({ ...current, [languageId]: saved }));
        setDrafts((current) => {
          if (current[languageId] !== draft) return current;
          const next = { ...current };
          delete next[languageId];
          return next;
        });
      }).catch((failure) => {
        setFailed(draft);
        setError(message(failure));
      }).finally(() => setSaving(undefined));
    }, 350);
    return () => window.clearTimeout(timer);
  }, [drafts, failed, saving]);

  function update(patch: Partial<LanguageTooling>) {
    setError("");
    setDrafts((current) => ({ ...current, [selected]: { ...(current[selected] ?? value), ...patch } }));
  }

  const usedPorts = new Set(Object.values({ ...stored, ...drafts }).flatMap((item) => item.mcpServers.map((server) => server.port)));

  return <div className={styles.page}>
    <h1>Skills / MCP / Tools</h1>
    <div className={styles.tabs} role="group" aria-label="Language">
      {languages.map((item) => <button type="button" key={item.id} aria-pressed={selected === item.id}
        className="secondary" onClick={() => {
          setParams({ language: item.id }, { replace: true }); setError("");
        }}>{item.label}{drafts[item.id] ? " •" : ""}</button>)}
    </div>
    {loading && <p className="hint">Loading language settings…</p>}
    {error && <p className="notice bad" role="alert">{error}</p>}
    {language && <>
      <SkillsPanel key={language.id} language={language} setLanguages={setLanguages}
        initialSelection={params.get("skill") === modernizationSkillSource.id && needsModernizationImport(language)
          ? modernizationSkillSource.id : undefined} />
      <fieldset className={styles.settings}>
        <p className="hint" role="status">{saving === selected ? "Saving changes…" :
          changed ? (value === failed ? "Changes could not be saved." :
            readyToSave(value) ? "Waiting to autosave…" : "Complete the required settings to autosave.") :
          "Language settings autosave."}</p>
        <McpPanel key={selected} language={selected} servers={value.mcpServers} jarCatalog={jarCatalog}
          usedPorts={usedPorts} changed={changed} update={(mcpServers) => update({ mcpServers })}
          refresh={() => {
            setError("");
            getJson<JarCatalog>("/api/tooling/mcp/jars").then(setJarCatalog).catch((failure) => setError(message(failure)));
          }} />
        {selected === "java" && <section className={styles.card}>
          <div className={styles.heading}><h2>JDK versions</h2><span className="hint">Coming soon</span></div>
          <JdkVersionsField versions={value.jdkVersions} update={(jdkVersions) => update({ jdkVersions })} />
          <p className="hint">Enter one version per line. Runs use the installed JDK.</p>
        </section>}
        <section className={styles.card}>
          <div className={styles.heading}><h2>Additional tools</h2><span className="hint">Coming soon</span></div>
          <ToolFields items={value.tools} update={(tools) => update({ tools })} addLabel="Add tool" />
        </section>
      </fieldset>
    </>}
  </div>;
}

function readyToSave(value: LanguageTooling) {
  const toolReady = (tool: Tool) => !!tool.name.trim() && !!tool.version.trim();
  return value.tools.every(toolReady) && value.mcpServers.every((server) =>
    !!server.name.trim() && server.tools.every(toolReady) &&
    (server.transport !== "http" || !server.name.startsWith("mcp-") || !!server.displayName?.trim()) &&
    (server.transport !== "jar" || (!!server.jar && server.port != null && Number.isInteger(server.port) &&
      server.port >= 1024 && server.port <= 65535)) &&
    (server.transport !== "http" || endpointReady(server.url)));
}

function endpointReady(value: string) {
  try {
    const url = new URL(value.trim());
    return !url.username && !url.password && !url.search && !url.hash &&
      (url.protocol === "https:" || (url.protocol === "http:" && ["localhost", "127.0.0.1", "[::1]"].includes(url.hostname)));
  } catch {
    return false;
  }
}

function McpPanel({ language, servers, jarCatalog, usedPorts, changed, update, refresh }: {
  language: string; servers: McpServer[]; jarCatalog: JarCatalog; usedPorts: Set<number | undefined>;
  changed: boolean; update: (servers: McpServer[]) => void; refresh: () => void;
}) {
  const [selection, setSelection] = useState("");
  const [preview, setPreview] = useState<McpServer>();
  const index = selection.startsWith("server:") ? Number(selection.slice(7)) : -1;
  const server = servers[index] ?? preview;

  function select(selection: string) {
    setSelection(selection);
    setPreview(undefined);
    if (selection === "new") {
      setPreview({ ...emptyServer, name: "mcp-" + crypto.randomUUID(), transport: "http" });
    } else if (selection.startsWith("jar:")) {
      const jar = selection.slice(4);
      const prototype = jar === "java-skills-http-0.2.0.jar";
      let port = 8086;
      while (usedPorts.has(port)) port++;
      setPreview({ ...emptyServer, name: "mcp-" + crypto.randomUUID(),
        displayName: prototype ? "Java Skills HTTP" : jar.replace(/\.jar$/, ""), jar, port,
        arguments: prototype ? "{port}" : "",
        tools: prototype ? ["get_rule", "search_rules"].map((name) => ({ name, version: "0.2.0" })) : [] });
    }
  }

  function edit(next: McpServer) {
    if (index >= 0) {
      update(servers.map((server, position) => position === index ? next : server));
    } else if (!readyToSave({ ...empty, mcpServers: [next] })) {
      setPreview(next);
    } else {
      update([...servers, next]);
      setSelection("server:" + servers.length);
      setPreview(undefined);
    }
  }

  return <section className={styles.card}>
    <div className={styles.heading}><h2>MCP servers</h2>
      <div className={styles.actions}>
        <button type="button" className="secondary" onClick={refresh}>Refresh JARs</button>
        <button type="button" className="secondary" onClick={() => select("new")}>Configure new MCP server</button>
      </div>
    </div>
    <label>MCP server<select aria-label="MCP server" value={selection} onChange={(event) => select(event.target.value)}>
      <option value="">Choose a server</option>
      {servers.map((server, index) => <option key={server.name || index} value={"server:" + index}>
        {server.displayName || (server.name.startsWith("mcp-") ? "New endpoint" : server.name)}
        {server.jar ? ` (file: ${server.jar} · port ${server.port ?? "unset"})` : server.url ? ` (${server.url})` : ""}
      </option>)}
      {jarCatalog.jars.filter((jar) => !servers.some((server) => server.jar === jar)).map((jar) => <option key={jar} value={"jar:" + jar}>
        {jar.replace(/\.jar$/, "")} (file: {jar})
      </option>)}
      <option value="new">Add an HTTP or HTTPS endpoint…</option>
    </select></label>
    {index < 0 && <p className="hint">For a local JAR, put it in the project’s <code>mcp/</code> folder and click <strong>Refresh JARs</strong>.
      For a running endpoint, use Streamable HTTP and enter the server URL.</p>}
    {server && <ServerFields key={server.name} server={server} index={index} language={language} jarCatalog={jarCatalog}
      changed={changed || index < 0} update={edit}
      add={index < 0 && server.transport === "jar" ? () => edit(server) : undefined}
      remove={() => {
        if (index >= 0) update(servers.filter((_, position) => position !== index));
        select("");
      }} />}
  </section>;
}

function JdkVersionsField({ versions, update }: { versions: string[]; update: (versions: string[]) => void }) {
  const [editing, setEditing] = useState<string>();
  return <label>Versions available in Launch batch
    <textarea rows={3} placeholder={"21\n25.0.1"} value={editing ?? versions.join("\n")}
      onChange={(event) => {
        setEditing(event.target.value);
        update(event.target.value.split("\n"));
      }} onBlur={() => setEditing(undefined)} />
  </label>;
}

function ServerFields({ server, index, language, jarCatalog, changed, update, add, remove }: {
  server: McpServer; index: number; language: string; jarCatalog: JarCatalog; changed: boolean;
  update: (server: McpServer) => void; add?: () => void; remove: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const set = <K extends keyof McpServer>(field: K, value: McpServer[K]) => {
    setNotice("");
    setError("");
    update({ ...server, [field]: value });
  };

  async function connect(stop = false) {
    setBusy(true);
    setNotice("");
    setError("");
    try {
      if (stop) {
        await postJson("/api/tooling/mcp/ports/" + server.port + "/stop");
        setNotice("Managed server stopped.");
      } else {
        const result = await postJson<ConnectionStatus>("/api/tooling/mcp/" + language + "/start", { name: server.name });
        setNotice("MCP health check passed at " + result.url);
      }
    } catch (failure) {
      setError(message(failure));
    } finally {
      setBusy(false);
    }
  }

  const displayName = server.displayName ?? (server.name.startsWith("mcp-") ? "" : server.name);
  return <fieldset className={styles.server} disabled={busy}>
    <legend>{displayName || "New MCP server"}</legend>
    <div className={styles.fields}>
      <label>Server display name<input value={displayName} onChange={(event) => set("displayName", event.target.value)} /></label>
      <label>Transport<select aria-label="Transport" value={server.transport} onChange={(event) => set("transport", event.target.value as McpServer["transport"])}>
        <option value="jar">Local JAR (HTTP)</option><option value="http">Streamable HTTP</option>
        <option value="stdio">Local command (planned)</option><option value="sse">Legacy SSE (planned)</option>
      </select></label>
      {server.transport === "jar" ? <>
        <label>JAR file<select aria-label="JAR file" value={server.jar || ""} onChange={(event) => {
          const jar = event.target.value;
          setNotice("");
          setError("");
          update({ ...server, jar, arguments: server.arguments ||
            (jar === "java-skills-http-0.2.0.jar" ? "{port}" : "") });
        }}>
          <option value="">Choose a JAR</option>
          {server.jar && !jarCatalog.jars.includes(server.jar) && <option value={server.jar}>{server.jar} (missing)</option>}
          {jarCatalog.jars.map((jar) => <option key={jar}>{jar}</option>)}
        </select></label>
        <label>Server port<input type="number" min={1024} max={65535} value={server.port ?? ""}
          placeholder="8086" onChange={(event) => set("port", event.target.value ? Number(event.target.value) : undefined)} /></label>
        <label>Endpoint path<input value={server.path ?? ""} placeholder="/mcp"
          onChange={(event) => set("path", event.target.value)} /></label>
        <label>Arguments<textarea rows={2} placeholder="One argument per line. Use {port} or {host} if needed."
          value={server.arguments} onChange={(event) => set("arguments", event.target.value)} /></label>
      </> : server.transport === "stdio" ? <>
        <label>Command<input value={server.command} onChange={(event) => set("command", event.target.value)} /></label>
        <label>Arguments<textarea rows={2} placeholder="One argument per line" value={server.arguments}
          onChange={(event) => set("arguments", event.target.value)} /></label>
      </> : <label>Server URL<input type="url" value={server.url} placeholder="https://example.com/mcp"
        onChange={(event) => set("url", event.target.value)} /></label>}
      {(server.transport === "jar" || server.transport === "stdio") &&
        <label>Environment variable names<textarea rows={2} placeholder="One name per line" value={server.environment}
          onChange={(event) => set("environment", event.target.value)} /></label>}
    </div>
    {server.transport === "jar" && !!server.port && <code>http://127.0.0.1:{server.port}{server.path || "/mcp"}</code>}
    <h3>Server tools</h3>
    <ToolFields items={server.tools} update={(tools) => set("tools", tools)} addLabel="Add server tool" />
    <div className={styles.actions}>
      {add && <button type="button" onClick={add}>Add to Launch batch</button>}
      {index >= 0 && (server.transport === "jar" || server.transport === "http") &&
        <button type="button" disabled={changed || !server.name || (server.transport === "jar" ? !server.jar : !server.url)}
          onClick={() => void connect()}>{busy ? "Checking…" : server.transport === "jar" ? "Start and test" : "Test connection"}</button>}
      {index >= 0 && server.transport === "jar" && !!server.port &&
        <button type="button" className="secondary" disabled={changed} onClick={() => void connect(true)}>Stop managed JAR</button>}
      {index >= 0 && <button type="button" className="secondary" aria-label={`Remove MCP server ${displayName}`} onClick={remove}>Remove server</button>}
    </div>
    {notice && <p role="status">{notice}</p>}
    {error && <p role="alert" className="notice bad">{error}</p>}
  </fieldset>;
}

function ToolFields({ items, update, addLabel }: { items: Tool[]; update: (items: Tool[]) => void; addLabel: string }) {
  function set(index: number, field: keyof Tool, value: string) {
    update(items.map((item, position) => position === index ? { ...item, [field]: value } : item));
  }
  return <div className={styles.toolList}>
    {items.map((item, index) => <div className={styles.tool} key={index}>
      <label>Tool name<input value={item.name} onChange={(event) => set(index, "name", event.target.value)} /></label>
      <label>Tool version<input value={item.version} onChange={(event) => set(index, "version", event.target.value)} /></label>
      <button type="button" className="secondary" aria-label={`Remove tool ${item.name || index + 1}`}
        onClick={() => update(items.filter((_, position) => position !== index))}>Remove</button>
    </div>)}
    <button type="button" className="secondary" onClick={() => update([...items, emptyTool])}>{addLabel}</button>
  </div>;
}

function SkillsPanel({ language, setLanguages, initialSelection = "" }: {
  language: SkillLanguage; setLanguages: Dispatch<SetStateAction<SkillLanguage[]>>; initialSelection?: string;
}) {
  const [selection, setSelection] = useState(initialSelection);
  const [newForm, setNewForm] = useState<number>();
  const [working, setWorking] = useState(false);
  const [status, setStatus] = useState("");
  const [error, setError] = useState("");
  const skill = language.skills.find((item) => item.id === selection);
  const showModernization = needsModernizationImport(language);
  const preset = showModernization && selection === modernizationSkillSource.id ? modernizationSkillSource : undefined;

  function show(next: CatalogSkill) {
    setLanguages((current) => current.map((item) => {
      if (item.id !== language.id) return item;
      const skills = item.skills.filter((entry) => entry.id !== next.id).map((entry) =>
        next.skillSourceId && entry.skillSourceId === next.skillSourceId ? { ...entry, name: next.name } : entry);
      return { ...item, skills: [...skills, next] };
    }));
  }

  async function change(action: () => Promise<void>) {
    setWorking(true);
    setStatus("");
    setError("");
    try {
      await action();
    } catch (failure) {
      setError(message(failure));
    } finally {
      setWorking(false);
    }
  }

  function select(id: string) {
    setSelection(id);
    setNewForm(undefined);
    setStatus("");
    setError("");
  }

  function configureNew() {
    setSelection("");
    setStatus("");
    setError("");
    setNewForm((current) => (current ?? 0) + 1);
  }

  return <section className={styles.card}>
    <div className={styles.heading}>
      <h2>Skills</h2><div className={styles.actions}><button type="button" className="secondary" disabled={working} onClick={() => void change(async () => {
        const catalog = await getJson<{ languages: SkillLanguage[] }>("/api/skills/setup");
        setLanguages(catalog.languages);
      })}>Refresh skills</button>
      <button type="button" className="secondary" disabled={working} onClick={configureNew}>Configure new skill</button></div>
    </div>
    <label>Skill<select aria-label="Skill" disabled={working} value={selection} onChange={(event) => select(event.target.value)}>
      <option value="">Choose a skill</option>
      {[...language.skills].sort((a, b) => a.name.localeCompare(b.name)).map((item) => <option key={item.id} value={item.id}>
        {item.name} ({item.repository || "file: " + (item.filename || item.id)}){item.skillCommit ? " · " + item.skillCommit.slice(0, 10) : ""}
      </option>)}
      {showModernization && <option value={modernizationSkillSource.id}>
        {modernizationSkillSource.name} ({modernizationSkillSource.repository}) · Import required
      </option>}
    </select></label>
    {!skill && !preset && <p className="hint">Put a Markdown skill or a bundle containing <code>SKILL.md</code> in
      <code> skills/{language.id}/</code> and click <strong>Refresh skills</strong>. For a Git skill, enter the repository URL.</p>}
    {preset && <p className="hint">Import this Git source to make the skill available in Launch batch.</p>}
    {skill && <div className={styles.fields}>
      <label>Skill display name<input key={skill.id + skill.name} defaultValue={skill.name} maxLength={120} disabled={working}
        onBlur={(event) => {
          const name = event.target.value.trim();
          if (name === skill.name) return;
          void change(async () => {
            const renamed = await putJson<CatalogSkill>(`/api/skills/${language.id}/${skill.id}/name`, { name });
            show(renamed);
            setStatus("Skill name saved.");
          });
        }}
        onKeyDown={(event) => { if (event.key === "Enter") event.currentTarget.blur(); }} /></label>
      <p className="hint">{skill.description}</p>
    </div>}
    {(skill?.repository || preset || newForm !== undefined) &&
      <GitSkillForm key={newForm === undefined ? selection : `new-${newForm}`} skill={skill} preset={preset} working={working}
        receive={(source) => void change(async () => {
          const imported = await postJson<CatalogSkill>("/api/skills/git", {
            language: language.id, ...source, name: skill?.name ?? source.name
          });
          show(imported);
          select(imported.id);
          setStatus("Available in Launch batch · " + imported.skillCommit);
        })} />}
    {skill?.skillCommit && <div className={styles.actions}>
      <button type="button" className="secondary" disabled={working} onClick={() => void change(async () => {
        const result = await postJson<{ commit: string }>(`/api/skills/git/${language.id}/${skill.id}/test`);
        setStatus("Repository fetch succeeded · " + result.commit);
      })}>Test Git access</button>
      <button type="button" className="secondary" disabled={working} onClick={() => void change(async () => {
        const updated = await postJson<CatalogSkill>(`/api/skills/git/${language.id}/${skill.id}/refresh`);
        show(updated);
        setSelection(updated.id);
        setStatus(updated.id === skill.id ? "Already at " + updated.skillCommit : "Imported " + updated.skillCommit);
      })}>Fetch latest</button>
      <button type="button" className="secondary" disabled={working} onClick={() => void change(async () => {
        await deleteJson(`/api/skills/git/${language.id}/${skill.id}`);
        setLanguages((current) => current.map((item) => item.id === language.id ?
          { ...item, skills: item.skills.filter((entry) => entry.id !== skill.id) } : item));
        setSelection("");
        setStatus("Removed from the skill picker.");
      })}>Remove skill</button>
    </div>}
    {status && <p className={styles.status} role="status">{status}</p>}
    {error && <p role="alert" className="notice bad">{error}</p>}
  </section>;
}

type GitSource = { name?: string; repository: string; skillPath: string; ref: string; rulesPath: string };
type GitTransport = "https" | "ssh";

function GitSkillForm({ skill, preset, working, receive }: {
  skill?: CatalogSkill; preset?: typeof modernizationSkillSource; working: boolean; receive: (source: GitSource) => void;
}) {
  const initial: GitSource = {
    name: preset?.name,
    repository: skill?.repository ?? preset?.repository ?? "",
    skillPath: skill?.skillPath ?? preset?.skillPath ?? "",
    ref: skill?.ref === "HEAD" ? "" : skill?.ref ?? "",
    rulesPath: skill?.skillRulesPath ?? ""
  };
  const initialTransport: GitTransport = initial.repository && !/^https:\/\//i.test(initial.repository) ? "ssh" : "https";
  const [transport, setTransport] = useState(initialTransport);
  const [source, setSource] = useState(initial);
  function set(key: keyof GitSource, value: string) {
    setSource((current) => ({ ...current, [key]: value }));
  }
  const changed = Object.keys(initial).some((key) => source[key as keyof GitSource] !== initial[key as keyof GitSource]);
  return <form className={styles.importForm} onSubmit={(event) => {
    event.preventDefault();
    if (!working && source.repository.trim() && (!skill || changed)) receive(source);
  }}>
    <div className={styles.fields}>
      {!skill && <label>Skill display name<input value={source.name ?? ""} maxLength={120}
        onChange={(event) => set("name", event.target.value)} /></label>}
      <label>Git transport<select value={transport} disabled={working} onChange={(event) => {
        const next = event.target.value as GitTransport;
        setTransport(next);
        set("repository", next === initialTransport ? initial.repository : "");
      }}>
        <option value="https">HTTPS</option>
        <option value="ssh">SSH</option>
      </select></label>
      <label>{transport === "ssh" ? "SSH repository URL" : "HTTPS repository URL"}
        <input required type={transport === "ssh" ? "text" : "url"} value={source.repository}
        placeholder={transport === "ssh" ? "git@git.example.com:team/repository.git" : "https://github.com/owner/repository"}
        onChange={(event) => set("repository", event.target.value)} /></label>
      <label>Skill file or folder<input value={source.skillPath} placeholder="Auto-detect SKILL.md"
        onChange={(event) => set("skillPath", event.target.value)} /></label>
      <label>Branch, tag or commit<input value={source.ref} placeholder="Default branch"
        onChange={(event) => set("ref", event.target.value)} /></label>
      <label>Reviewed Codex rules file (optional)<input value={source.rulesPath} placeholder="path/to/command.rules"
        onChange={(event) => set("rulesPath", event.target.value)} /></label>
    </div>
    {transport === "ssh" && <p className="hint">Copy the SSH clone URL from your Git host. Git uses this machine’s SSH configuration and agent.</p>}
    <button type="submit" disabled={working || !source.repository.trim() || (!!skill && !changed)}>
      {working ? "Working…" : skill ? "Import from updated source" : "Import Git skill"}
    </button>
  </form>;
}

function message(failure: unknown) {
  return failure instanceof Error ? failure.message : String(failure);
}
