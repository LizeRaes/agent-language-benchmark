import type { AnalyzeReport, GroupResult } from "../comparison";
import { valueOf } from "./findings";
import { languageName, shortAgent } from "../tags";

export type RelativePart = {
  within: string;
  label: string;
  pct: number;
  value: number;
  baseline: number;
};

export type RelativeBar = {
  key: string;
  label: string;
  pct: number | null;
  parts: RelativePart[];
  method: "within" | "overall";
  withinLabel: string;
};

/**
 * Compare groups as the mean of within-factor percent gaps, not pooled
 * absolutes. A pricey agent cannot lift Java just because its dollars are
 * larger: Java is +x% vs Claude's own average, +y% vs Codex's, then those
 * percentages are averaged.
 */
export function explorerRelativeBars(
  report: AnalyzeReport,
  groups: GroupResult[],
  metric: string,
  mode: "adjusted" | "raw"
): RelativeBar[] {
  const compare = report.compare;
  if (compare === "language" || compare === "agent") {
    const within = compare === "language" ? "agent" : "language";
    const bars = withinFactorBars(report, groups, compare, within, metric, mode);
    if (bars.some((bar) => bar.pct != null)) {
      return bars;
    }
  }
  return overallBars(groups, metric, mode);
}

function withinFactorBars(
  report: AnalyzeReport,
  groups: GroupResult[],
  compare: "language" | "agent",
  within: "language" | "agent",
  metric: string,
  mode: "adjusted" | "raw"
): RelativeBar[] {
  const collected = new Map<string, RelativePart[]>();
  const withins = unique(report.interaction.map((point) => point[within]));
  for (const slice of withins) {
    const rows: Array<{ group: string; value: number }> = [];
    for (const point of report.interaction) {
      if (point[within] !== slice) continue;
      const value = valueOf(point, metric, mode);
      if (value == null || Number.isNaN(value)) continue;
      rows.push({ group: point[compare], value });
    }
    if (rows.length < 2) continue;
    const baseline = mean(rows.map((row) => row.value));
    if (baseline == null || baseline === 0) continue;
    for (const row of rows) {
      const list = collected.get(row.group) ?? [];
      list.push({
        within: slice,
        label: prettyWithin(within, slice),
        pct: (row.value / baseline - 1) * 100,
        value: row.value,
        baseline
      });
      collected.set(row.group, list);
    }
  }
  const withinLabel = within === "agent" ? "agent" : "language";
  return groups.map((group) => {
    const parts = collected.get(group.key) ?? [];
    const pct = parts.length === 0 ? null : mean(parts.map((part) => part.pct));
    return {
      key: group.key,
      label: prettyGroup(compare, group.key, group.label),
      pct,
      parts,
      method: "within" as const,
      withinLabel
    };
  });
}

function overallBars(groups: GroupResult[], metric: string, mode: "adjusted" | "raw"): RelativeBar[] {
  const values = groups.map((group) => {
    const estimate = group.metrics[metric];
    const value = mode === "raw" ? estimate?.rawMean : (estimate?.adjustedAvailable ? estimate.adjustedMean : null);
    return value == null || Number.isNaN(value) ? null : value;
  });
  const baseline = mean(values.filter((value): value is number => value != null));
  return groups.map((group, index) => {
    const value = values[index];
    const pct = baseline == null || baseline === 0 || value == null ? null : (value / baseline - 1) * 100;
    return {
      key: group.key,
      label: group.label,
      pct,
      parts: pct == null || value == null || baseline == null ? [] : [{
        within: "all",
        label: "Overall mean",
        pct,
        value,
        baseline
      }],
      method: "overall" as const,
      withinLabel: "group"
    };
  });
}

export function formatSignedPct(value: number | null | undefined): string {
  if (value == null || Number.isNaN(value)) return "—";
  const abs = Math.abs(value);
  const rounded = abs >= 10 ? value.toFixed(0) : value.toFixed(1);
  if (Number(rounded) === 0) return "avg";
  return `${value > 0 ? "+" : ""}${rounded}%`;
}

export function percentDomain(values: Array<number | null>): number {
  const mag = Math.max(10, ...values.filter((value): value is number => value != null).map((value) => Math.abs(value)));
  return Math.ceil(mag / 5) * 5;
}

function prettyGroup(compare: "language" | "agent", key: string, fallback: string): string {
  if (compare === "language") return languageName(key);
  if (compare === "agent") return shortAgent(key);
  return fallback || key;
}

function prettyWithin(within: "language" | "agent", id: string): string {
  return within === "agent" ? shortAgent(id) : languageName(id);
}

function mean(values: number[]): number | null {
  if (values.length === 0) return null;
  return values.reduce((sum, value) => sum + value, 0) / values.length;
}

function unique(values: string[]): string[] {
  return [...new Set(values)];
}
