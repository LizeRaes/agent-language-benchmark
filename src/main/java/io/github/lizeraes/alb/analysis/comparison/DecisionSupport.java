package io.github.lizeraes.alb.analysis.comparison;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class DecisionSupport {

    private final ComparisonEngine engine;

    public DecisionSupport(ComparisonEngine engine) {
        this.engine = engine;
    }

    public void attach(List<RunObservation> runs, ComparisonQuery base, ComparisonReport report) {
        ComparisonQuery comboQuery = base.copy();
        comboQuery.compare = Dimension.AGENT_LANGUAGE.id();
        comboQuery.controls = new ArrayList<>(List.of(Dimension.TASK.id(), Dimension.PERFORMANCE_TRACK.id()));
        comboQuery.bootstrapSamples = 0;
        ComparisonReport combo = engine.analyze(runs, comboQuery);
        report.interaction = interaction(combo, runs);
        report.pareto = pareto(combo);
        report.guidelines = guidelines(runs, base);
    }

    private List<ComparisonReport.InteractionPoint> interaction(ComparisonReport combo, List<RunObservation> runs) {
        Set<String> agents = new LinkedHashSet<>();
        Set<String> languages = new LinkedHashSet<>();
        Map<String, ComparisonReport.GroupResult> byKey = new LinkedHashMap<>();
        for (ComparisonReport.GroupResult group : combo.groups) {
            String[] parts = splitCombo(group.key);
            if (parts == null) {
                continue;
            }
            agents.add(parts[0]);
            languages.add(parts[1]);
            byKey.put(group.key, group);
        }
        if (agents.isEmpty()) {
            for (RunObservation run : runs) {
                agents.add(run.agent());
                languages.add(run.language());
            }
        }
        List<ComparisonReport.InteractionPoint> points = new ArrayList<>();
        for (String agent : agents) {
            for (String language : languages) {
                ComparisonReport.InteractionPoint point = new ComparisonReport.InteractionPoint();
                point.agent = agent;
                point.language = language;
                ComparisonReport.GroupResult group = byKey.get(agent + " × " + language);
                if (group == null) {
                    point.missing = true;
                    point.runs = (int) runs.stream().filter(run -> agent.equals(run.agent()) && language.equals(run.language())).count();
                    points.add(point);
                    continue;
                }
                point.matchedTasks = group.matchedTasks;
                point.lowEvidence = group.lowEvidence;
                point.runs = group.runs;
                point.eligibleRuns = group.eligibleRuns;
                point.successes = (int) runs.stream()
                        .filter(run -> agent.equals(run.agent()) && language.equals(run.language()) && run.successful())
                        .count();
                ComparisonReport.MetricEstimate success = group.metrics.get(MetricCatalog.SUCCESS_RATE);
                if (success != null && success.includedAdjusted != null) {
                    point.includedAdjusted = success.includedAdjusted;
                }
                for (Map.Entry<String, ComparisonReport.MetricEstimate> entry : group.metrics.entrySet()) {
                    ComparisonReport.MetricEstimate estimate = entry.getValue();
                    if (estimate == null) {
                        continue;
                    }
                    if (estimate.rawN != null && estimate.rawN > 0) {
                        point.nByMetric.put(entry.getKey(), estimate.rawN);
                    }
                    if (estimate.rawMean != null) {
                        point.raw.put(entry.getKey(), estimate.rawMean);
                    }
                    if (estimate.adjustedAvailable && estimate.adjustedMean != null) {
                        point.adjusted.put(entry.getKey(), estimate.adjustedMean);
                    }
                }
                points.add(point);
            }
        }
        return points;
    }

    private ComparisonReport.ParetoView pareto(ComparisonReport combo) {
        ComparisonReport.ParetoView view = new ComparisonReport.ParetoView();
        boolean completeListPrice = completeAmongObserved(combo, MetricCatalog.LIST_PRICE_CENTS);
        boolean completeCost = completeAmongObserved(combo, MetricCatalog.COST);
        boolean anyRuntime = combo.groups.stream().anyMatch(group -> present(group, MetricCatalog.RUNTIME_P95));
        view.xMetric = completeListPrice ? MetricCatalog.LIST_PRICE_CENTS : (completeCost ? MetricCatalog.COST : MetricCatalog.TOKENS);
        view.yMetric = anyRuntime ? MetricCatalog.RUNTIME_P95 : MetricCatalog.TIME_MS;
        view.xLabel = completeListPrice ? "List-price cost (¢)" : (completeCost ? "Reported cost (¢)" : "Development tokens (K)");
        view.yLabel = anyRuntime ? "Resulting runtime p95 (ms)" : "Implementation time";
        view.note = "Lower is better on both axes. Points with a missing coordinate are omitted from the frontier. "
                + "The frontier uses a common eligible population of agent × language combinations with both objectives present, not raw averages.";
        List<ComparisonReport.ParetoPoint> scored = new ArrayList<>();
        for (ComparisonReport.GroupResult group : combo.groups) {
            String[] parts = splitCombo(group.key);
            if (parts == null) {
                continue;
            }
            ComparisonReport.ParetoPoint point = new ComparisonReport.ParetoPoint();
            point.agent = parts[0];
            point.language = parts[1];
            point.key = group.key;
            point.matchedTasks = group.matchedTasks;
            point.lowEvidence = group.lowEvidence;
            point.x = value(group, view.xMetric);
            point.y = value(group, view.yMetric);
            point.missing = point.x == null || point.y == null;
            scored.add(point);
        }
        for (ComparisonReport.ParetoPoint point : scored) {
            if (point.missing) {
                continue;
            }
            boolean dominated = false;
            for (ComparisonReport.ParetoPoint other : scored) {
                if (other.missing || other == point) {
                    continue;
                }
                boolean asGood = other.x <= point.x && other.y <= point.y;
                boolean better = other.x < point.x || other.y < point.y;
                if (asGood && better) {
                    dominated = true;
                    break;
                }
            }
            point.onFrontier = !dominated;
        }
        view.points = scored;
        return view;
    }

    private ComparisonReport.GuidelineView guidelines(List<RunObservation> runs, ComparisonQuery base) {
        ComparisonReport.GuidelineView view = new ComparisonReport.GuidelineView();
        Set<String> agents = new LinkedHashSet<>();
        Set<String> categories = new LinkedHashSet<>();
        for (RunObservation run : runs) {
            agents.add(run.agent());
            categories.add(run.category());
        }
        view.agents = new ArrayList<>(agents);
        view.categories = new ArrayList<>(categories);
        view.profiles.add(profile("balanced", "Balanced development and performance", runs, base, agents, categories, "balanced"));
        view.profiles.add(profile("min_cost", "Minimize development cost", runs, base, agents, categories, "min_cost"));
        view.profiles.add(profile("max_performance", "Maximize resulting code performance", runs, base, agents, categories, "max_performance"));
        return view;
    }

    private ComparisonReport.GuidelineProfile profile(
            String id,
            String label,
            List<RunObservation> runs,
            ComparisonQuery base,
            Set<String> agents,
            Set<String> categories,
            String mode
    ) {
        ComparisonReport.GuidelineProfile profile = new ComparisonReport.GuidelineProfile();
        profile.id = id;
        profile.label = label;
        for (String category : categories) {
            for (String agent : agents) {
                profile.cells.add(cell(runs, base, agent, category, mode, id));
            }
        }
        return profile;
    }

    private ComparisonReport.GuidelineCell cell(
            List<RunObservation> runs,
            ComparisonQuery base,
            String agent,
            String category,
            String mode,
            String profileId
    ) {
        ComparisonReport.GuidelineCell cell = new ComparisonReport.GuidelineCell();
        cell.profile = profileId;
        cell.agent = agent;
        cell.category = category;
        ComparisonQuery query = base.copy();
        query.compare = Dimension.LANGUAGE.id();
        query.agents = new ArrayList<>(List.of(agent));
        query.categories = new ArrayList<>(List.of(category));
        query.controls = new ArrayList<>(List.of(Dimension.TASK.id(), Dimension.PERFORMANCE_TRACK.id()));
        query.bootstrapSamples = 0;
        ComparisonReport slice = engine.analyze(runs, query);
        List<ComparisonReport.GroupResult> candidates = slice.groups.stream()
                .filter(group -> {
                    ComparisonReport.MetricEstimate success = group.metrics.get(MetricCatalog.SUCCESS_RATE);
                    return success != null && success.adjustedAvailable;
                })
                .toList();
        if (candidates.isEmpty() || !slice.adjustedAvailable) {
            cell.insufficient = true;
            cell.reason = "Insufficient evidence for a controlled language comparison in this agent and task type.";
            return cell;
        }
        ComparisonReport.GroupResult winner = candidates.stream()
                .min(Comparator.comparingDouble(group -> score(group, mode)))
                .orElse(null);
        if (winner == null) {
            cell.insufficient = true;
            cell.reason = "No language had a usable adjusted estimate.";
            return cell;
        }
        cell.language = winner.key;
        cell.matchedTasks = winner.matchedTasks;
        cell.lowEvidence = winner.lowEvidence || winner.matchedTasks < base.minTasks;
        cell.reason = reason(winner, candidates, mode);
        if (cell.lowEvidence) {
            cell.reason += " Evidence is still thin (" + winner.matchedTasks + " matched tasks).";
        }
        return cell;
    }

    private static double score(ComparisonReport.GroupResult group, String mode) {
        Double success = adj(group, MetricCatalog.SUCCESS_RATE);
        Double tokens = adj(group, MetricCatalog.TOKENS);
        Double time = adj(group, MetricCatalog.TIME_MS);
        Double cost = adj(group, MetricCatalog.COST);
        Double runtime = adj(group, MetricCatalog.HARNESS_WALL);
        if (runtime == null) {
            runtime = adj(group, MetricCatalog.RUNTIME_P95);
        }
        return switch (mode) {
            case "min_cost" -> cost != null ? cost : (tokens != null ? tokens : Double.POSITIVE_INFINITY);
            case "max_performance" -> runtime != null ? runtime : (time != null ? time : Double.POSITIVE_INFINITY);
            default -> {
                double successPenalty = success == null ? 1 : 1 - success;
                double resource = tokens != null ? Math.log(Math.max(tokens, 1)) : 0;
                double duration = time != null ? Math.log(Math.max(time, 1)) : 0;
                yield successPenalty * 10 + resource * 0.15 + duration * 0.05;
            }
        };
    }

    private static String reason(ComparisonReport.GroupResult winner, List<ComparisonReport.GroupResult> all, String mode) {
        String metric = switch (mode) {
            case "min_cost" -> adj(winner, MetricCatalog.COST) != null ? "reported cost" : "tokens";
            case "max_performance" -> adj(winner, MetricCatalog.HARNESS_WALL) != null || adj(winner, MetricCatalog.RUNTIME_P95) != null
                    ? "resulting runtime"
                    : "development time";
            default -> "success and development tokens";
        };
        return winner.key + " is the best observed language for this agent and task type on adjusted " + metric
                + " (" + winner.matchedTasks + " matched tasks).";
    }

    private static boolean completeAmongObserved(ComparisonReport combo, String metric) {
        List<ComparisonReport.GroupResult> observed = combo.groups.stream()
                .filter(group -> present(group, MetricCatalog.TOKENS) || present(group, MetricCatalog.TIME_MS))
                .toList();
        return !observed.isEmpty() && observed.stream().allMatch(group -> present(group, metric));
    }

    private static boolean present(ComparisonReport.GroupResult group, String metric) {
        return value(group, metric) != null;
    }

    private static Double value(ComparisonReport.GroupResult group, String metric) {
        return adj(group, metric);
    }

    private static Double adj(ComparisonReport.GroupResult group, String metric) {
        ComparisonReport.MetricEstimate estimate = group.metrics.get(metric);
        if (estimate == null || !estimate.adjustedAvailable || estimate.adjustedMean == null) {
            return null;
        }
        return estimate.adjustedMean;
    }

    private static String[] splitCombo(String key) {
        if (key == null || !key.contains(" × ")) {
            return null;
        }
        int idx = key.indexOf(" × ");
        return new String[]{key.substring(0, idx), key.substring(idx + 3)};
    }
}
