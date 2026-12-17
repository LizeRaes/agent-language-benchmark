import { useEffect, useState } from "react";
import { getJson, type AgentStatus, type TaskSummary } from "../api";

import type { ToolingOptions } from "./tooling";

type Option = { id: string; label: string; detail?: string; disabled?: boolean };
export type CatalogSkill = { id: string; name: string; description?: string; skillCommit?: string; skillSourceId?: string; skillPath?: string; skillRulesPath?: string; filename?: string; repository?: string; ref?: string };
export type SkillLanguage = { id: string; label: string; folder: string; localFolder: string; skills: CatalogSkill[] };
type Parameter = { id: string; label: string; category: string; description: string; supported: boolean };

type Catalog = {
  tasks: TaskSummary[];
  agents: AgentStatus[];
  languages: Option[];
  profiles: Option[];
  parameters: Parameter[];
  skills: SkillLanguage[];
  tooling: Record<string, ToolingOptions>;
};

const emptyCatalog: Catalog = { tasks: [], agents: [], languages: [], profiles: [], parameters: [], skills: [], tooling: {} };

export function useBatchCatalog() {
  const [catalog, setCatalog] = useState(emptyCatalog);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  useEffect(() => {
    let active = true;
    function refreshInterventions() {
      getJson<{ languages: SkillLanguage[] }>("/api/skills").then(({ languages }) => {
        if (active) setCatalog((current) => ({ ...current, skills: languages }));
      }).catch(() => { /* Keep the last available skill catalog. */ });
      getJson<Record<string, ToolingOptions>>("/api/tooling/options").then((tooling) => {
        if (active) setCatalog((current) => ({ ...current, tooling }));
      }).catch(() => { /* Keep the last available tooling catalog. */ });
    }
    window.addEventListener("focus", refreshInterventions);
    Promise.all([
      getJson<TaskSummary[]>("/api/tasks"),
      getJson<AgentStatus[]>("/api/agents/status"),
      getJson<{ languages: { id: string; name: string }[]; toolingProfiles: { id: string; description: string }[] }>("/api/meta"),
      getJson<Parameter[]>("/api/experiments/parameters"),
      getJson<{ languages: SkillLanguage[] }>("/api/skills"),
      getJson<Record<string, ToolingOptions>>("/api/tooling/options")
    ]).then(([tasks, agents, meta, parameters, skillList, tooling]) => {
      if (!active) return;
      setCatalog({
        tasks, agents, parameters, skills: skillList.languages, tooling,
        languages: meta.languages.map((item) => ({ id: item.id, label: item.name })),
        profiles: meta.toolingProfiles.map((item) => ({ id: item.id, label: item.id, detail: item.description }))
      });
      setLoading(false);
    }).catch((failure) => {
      if (!active) return;
      setError(String(failure));
      setLoading(false);
    });
    return () => {
      active = false;
      window.removeEventListener("focus", refreshInterventions);
    };
  }, []);
  return { ...catalog, loading, error };
}

export type { Option, Parameter };
