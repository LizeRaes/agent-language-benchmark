import { type RunRow } from "../../api";
import type { ContextSummary } from "../../components/ExperimentContext";
import type { LaunchFields } from "../BatchFields";
import type { Matrix } from "../../components/BatchParameters";
import type { WorkEstimate } from "../../components/EstimateSummary";
import type { AnalysisSettings } from "../../comparison/overview";

export type Sources = { manual: string[]; batches: Record<string, string[]>; excluded: string[]; matching?: string[];
  excludeSkills?: boolean; excludeMcp?: boolean };
export type Configuration = { id: string; labels: Record<string, string>; parameters: Record<string, unknown> };
export type Plan = {
  request: Matrix; taskTypes: string[]; version: string; configurations: Configuration[]; unsupported: Record<string, number>; context?: ContextSummary;
};
export type Editor = { fields: LaunchFields; omittedMatches: string[]; omittedMissing: string[] };
export type Draft = { name: string; notes: string; hypothesis: string; revision: number; sources: Sources; plan: Plan | null;
  editor?: Editor; analysis?: AnalysisSettings };
export type Saved = { id: string; draft: Draft };
export type Evidence = { id: string; fit: string; status: string; eligible: boolean; pending: boolean; reason: string };
export type CoverageRow = {
  configuration: Configuration; selected: string[]; available: string[]; pending: string[]; contextDifferences: string[];
  remaining: number; toLaunch: number; status: "Complete" | "Pending" | "Partial" | "Missing"; blocker: string;
};
export type Coverage = { rows: CoverageRow[]; evidence: Evidence[]; estimates?: Record<string, WorkEstimate>; parameterExcluded?: string[] };
export type BatchPreview = { all: string[]; matching: string[]; outside: number; unknown: number; pending: number; ineligible: number };
export type ReviewOptions = { configurationIds: string[] | null; reuse: boolean; chosen: string[] | null; extra: number | null };
export type Review = {
  token: string; rows: { configuration: Configuration; candidates: string[]; reuse: string[]; queued: number; blocker: string }[];
  reuseCount: number; queueCount: number; issue: string;
};
export type Confirmation = {
  saved: Saved; review: Review | null; receipt: { batchId: string | null; added: number; queued: number } | null;
};
export type RunIndex = Map<string, RunRow>;

export const api = "/api/comparison-builder";
export const emptyDraft: Draft = {
  name: "", notes: "", hypothesis: "", revision: 0, sources: { manual: [], batches: {}, excluded: [] }, plan: null
};
export const activeStatuses = new Set(["queued", "preparing", "agent_running", "evaluating", "paused", "running"]);

export function selectedIds(sources: Sources, parameterExcluded?: Set<string>) {
  const ids = new Set([...sources.manual, ...Object.values(sources.batches).flat(), ...(sources.matching ?? [])]);
  sources.excluded.forEach((id) => ids.delete(id));
  parameterExcluded?.forEach((id) => ids.delete(id));
  return ids;
}

export function configurationTitle(configuration: Configuration) {
  const { labels, parameters } = configuration;
  return [labels.Language, labels.Task?.split(" · ")[0], labels["Coding agent"], labels.MCP ? "MCP " + labels.MCP : "",
    labels.Model === "Agent default" ? "" : labels.Model,
    parameters.skillId ? [String(labels.Skill).split(" · ")[0], typeof parameters.skillCommit === "string" ? parameters.skillCommit.slice(0, 10) : ""].filter(Boolean).join(" ") : "",
    labels["Tooling profile"] === "baseline" ? "" : labels["Tooling profile"],
    labels["Performance track"] === "Out of the box" ? "" : labels["Performance track"]].filter(Boolean).join(" · ");
}
