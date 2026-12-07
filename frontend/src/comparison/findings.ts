import { formatMetric, type AnalyzeReport } from "../comparison";
import { languageName, shortAgent } from "../tags";

export function derivedFindings(report: AnalyzeReport): string[] {
  const findings: string[] = [];
  const d = report.dataset;
  if (d.selectedRuns > 0 && d.successfulRuns === d.selectedRuns && d.failedRuns === 0) {
    findings.push(`All ${d.selectedRuns} selected runs passed their acceptance tests.`);
  }
  if (d.uniqueTasks <= 1) {
    findings.push("Only one unique task has been evaluated.");
  }

  const observed = report.interaction.filter((point) => !point.missing);
  const missing = report.interaction.filter((point) => point.missing);
  if (missing.length && observed.length) {
    const agentsMissingLang = new Map<string, string[]>();
    for (const point of missing) {
      const list = agentsMissingLang.get(point.agent) ?? [];
      list.push(languageName(point.language));
      agentsMissingLang.set(point.agent, list);
    }
    for (const [agent, languages] of agentsMissingLang) {
      const present = observed.filter((point) => point.agent === agent);
      if (present.length === 1) {
        findings.push(
          `${shortAgent(agent)} is excluded from the overall adjusted ${report.compareLabel.toLowerCase()} comparison because ${languages.join(" and ")} observations are missing.`
        );
      }
    }
  }

  if (report.compare === "language" && report.adjustedAvailable) {
    const tokens = report.groups
      .map((group) => ({
        label: group.label,
        value: group.metrics["tokens.total"]?.adjustedAvailable ? group.metrics["tokens.total"].adjustedMean : null,
        n: group.metrics["tokens.total"]?.includedAdjusted ?? group.matchedTasks
      }))
      .filter((row) => row.value != null) as Array<{ label: string; value: number; n: number }>;
    if (tokens.length >= 2) {
      const sorted = [...tokens].sort((a, b) => a.value - b.value);
      const best = sorted[0];
      const worst = sorted[sorted.length - 1];
      if (worst.value > 0 && best.value !== worst.value) {
        const pct = ((1 - best.value / worst.value) * 100);
        if (pct >= 5) {
          findings.push(
            `${prettyGroup(best.label)} consumed ${pct.toFixed(0)}% fewer adjusted tokens than ${prettyGroup(worst.label)} in the matched ${report.compareLabel.toLowerCase()} comparison.`
          );
        }
      }
    }
  }

  if (!report.adjustedAvailable && report.adjustedUnavailableReason) {
    findings.push(report.adjustedUnavailableReason);
  } else if (report.support.includedAdjusted && report.support.eligibleRuns) {
    const matchedGroups = report.groups.filter((group) => group.metrics.success_rate?.adjustedAvailable || group.matchedTasks > 0);
    if (matchedGroups.length) {
      findings.push(
        `${report.compareLabel} comparison uses ${report.support.includedAdjusted} matched runs across ${matchedGroups.map((group) => prettyGroup(group.label)).join(" + ")}.`
      );
    }
  }

  return findings.slice(0, 5);
}

export function evidenceLevel(report: AnalyzeReport): string {
  const d = report.dataset;
  if (d.uniqueTasks < 3 || d.selectedRuns < 5) return "Low evidence";
  if (d.uniqueTasks < 8) return "Limited evidence";
  return "Moderate evidence";
}

export function evidenceLine(report: AnalyzeReport): string {
  const d = report.dataset;
  return [
    `${d.selectedRuns} runs`,
    `${d.successfulRuns} passed`,
    `${d.uniqueTasks} unique task${d.uniqueTasks === 1 ? "" : "s"}`,
    `${d.uniqueAgents} agent${d.uniqueAgents === 1 ? "" : "s"}`,
    `${d.uniqueLanguages} language${d.uniqueLanguages === 1 ? "" : "s"}`
  ].join(" · ");
}

export function inclusionCaption(report: AnalyzeReport): string {
  const bits: string[] = [];
  if (report.adjustedAvailable) {
    bits.push(
      `${report.compareLabel}: ${report.support.includedAdjusted} matched runs / ${report.support.eligibleRuns} eligible · ${report.support.sharedStrata}/${report.support.totalStrata} shared strata`
    );
  } else {
    bits.push(report.adjustedUnavailableReason || "Controlled comparison unavailable.");
  }
  const descriptive = report.heatmap.filter((cell) => !cell.missing && (cell.includedAdjusted ?? 0) === 0 && cell.runs > 0);
  if (descriptive.length) {
    bits.push(
      `Descriptive only (not in the matched ${report.compareLabel.toLowerCase()} set): ${descriptive.map((cell) => `${shortAgent(cell.agent)}/${prettyGroup(cell.language)}`).join(", ")}.`
    );
  }
  return bits.join(" ");
}

export function valueOf(
  point: AnalyzeReport["interaction"][number],
  metric: string,
  mode: "adjusted" | "raw"
): number | null {
  if (point.missing) return null;
  const source = mode === "raw" ? point.raw : point.adjusted;
  const value = source?.[metric];
  return value == null ? null : value;
}

function prettyGroup(label: string): string {
  if (label.includes(" × ")) {
    return label.split(" × ").map(prettyGroup).join(" × ");
  }
  return languageName(label) === label ? shortAgent(label) : languageName(label);
}

export { formatMetric };
