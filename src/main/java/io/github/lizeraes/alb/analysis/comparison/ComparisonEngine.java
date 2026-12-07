package io.github.lizeraes.alb.analysis.comparison;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

public final class ComparisonEngine {

    public static final String METHOD_VERSION = "alb-compare-1";

    public ComparisonReport analyze(List<RunObservation> runs, ComparisonQuery query) {
        if (query == null) {
            query = new ComparisonQuery();
        }
        Dimension compare = query.dimension();
        List<Dimension> controls = query.resolvedControls();
        Weighting weighting = query.weighting();
        List<MetricSpec> specs = query.metricSpecs();

        ComparisonReport report = new ComparisonReport();
        report.methodVersion = METHOD_VERSION;
        report.compare = compare.id();
        report.compareLabel = compare.label();
        report.controls = controls.stream().map(Dimension::id).toList();
        report.weighting = weighting.id();
        report.weightingNote = weightingNote(weighting, controls);
        report.baseline = blank(query.baseline) ? null : query.baseline;
        report.query.put("compare", query.compare);
        report.query.put("controls", report.controls);
        report.query.put("weighting", report.weighting);
        report.query.put("outcome", query.outcome);
        report.query.put("commonSupport", query.commonSupport);
        report.query.put("bootstrapSeed", query.bootstrapSeed);
        report.query.put("methodVersion", METHOD_VERSION);

        List<ComparisonReport.ExcludedRow> excluded = new ArrayList<>();
        List<RunObservation> selected = select(runs, query, excluded);
        List<RunObservation> eligible = new ArrayList<>();
        for (RunObservation run : selected) {
            String reason = eligibilityReason(run, query);
            if (reason != null) {
                excluded.add(exclude(run, reason, compare));
            } else {
                eligible.add(run);
            }
        }

        fillDataset(report, runs, selected, eligible);
        fillCombinations(report, selected, eligible, compare, controls);
        fillHeatmap(report, selected);

        List<String> groups = eligible.stream()
                .map(run -> run.groupKey(compare))
                .distinct()
                .sorted()
                .toList();
        if (groups.isEmpty()) {
            groups = selected.stream().map(run -> run.groupKey(compare)).distinct().sorted().toList();
        }
        report.baseline = resolveBaseline(report.baseline, groups);

        Map<String, Integer> exclusionCounts = new LinkedHashMap<>();
        for (ComparisonReport.ExcludedRow row : excluded) {
            exclusionCounts.merge(row.reason, 1, Integer::sum);
        }
        report.support.selectedRuns = selected.size();
        report.support.eligibleRuns = eligible.size();
        report.support.exclusionCounts = exclusionCounts;
        report.excluded = excluded;

        for (MetricSpec spec : specs) {
            ComparisonReport.MetricInfo info = new ComparisonReport.MetricInfo();
            info.id = spec.id();
            info.label = spec.label();
            info.family = spec.family();
            info.higherBetter = spec.higherBetter();
            info.successOnly = spec.successOnly();
            info.composite = spec.composite();
            info.availabilityNote = availabilityNote(spec);
            report.metrics.add(info);
        }

        Map<String, Map<String, ComparisonReport.MetricEstimate>> byGroup = new LinkedHashMap<>();
        for (String group : groups) {
            byGroup.put(group, new LinkedHashMap<>());
        }

        Set<String> sharedKeysForPrimary = Set.of();
        boolean firstNonComposite = true;
        for (MetricSpec spec : specs) {
            if (spec.composite()) {
                continue;
            }
            MetricComputation computed = computeMetric(eligible, spec, compare, controls, weighting, query, groups);
            if (firstNonComposite) {
                sharedKeysForPrimary = computed.sharedKeys;
                firstNonComposite = false;
                report.support.totalStrata = computed.totalStrata;
                report.support.sharedStrata = computed.sharedKeys.size();
                report.support.sharedStratumKeys = new ArrayList<>(computed.sharedKeys);
                report.support.coveragePct = computed.totalStrata == 0
                        ? null
                        : 100.0 * computed.sharedKeys.size() / computed.totalStrata;
                report.support.includedAdjusted = computed.includedAdjusted;
                report.support.excludedAdjusted = Math.max(0, eligible.size() - computed.includedAdjusted);
                applySharedInclusion(report, eligible, computed.sharedKeys, controls);
                report.adjustedAvailable = !computed.sharedKeys.isEmpty();
                if (!report.adjustedAvailable) {
                    report.adjustedUnavailableReason = "No shared strata across the compared groups after filters. A controlled comparison is unavailable.";
                    report.warnings.add(report.adjustedUnavailableReason);
                }
                report.weights = computed.weights;
            }
            for (String group : groups) {
                byGroup.get(group).put(spec.id(), computed.byGroup.get(group));
            }
        }

        for (MetricSpec spec : specs) {
            if (!spec.composite()) {
                continue;
            }
            String resourceId = MetricCatalog.resourceForPerSuccess(spec.id());
            for (String group : groups) {
                ComparisonReport.MetricEstimate resource = byGroup.get(group).get(resourceId);
                ComparisonReport.MetricEstimate success = byGroup.get(group).get(MetricCatalog.SUCCESS_RATE);
                byGroup.get(group).put(spec.id(), perSuccess(spec, resource, success));
            }
        }

        applyBaseline(byGroup, specs, report.baseline, query);
        applyBootstrap(eligible, specs, compare, controls, weighting, query, groups, byGroup, sharedKeysForPrimary);

        for (String group : groups) {
            List<RunObservation> groupRuns = eligible.stream().filter(run -> group.equals(run.groupKey(compare))).toList();
            ComparisonReport.GroupResult row = new ComparisonReport.GroupResult();
            row.key = group;
            row.label = group;
            row.runs = (int) selected.stream().filter(run -> group.equals(run.groupKey(compare))).count();
            row.eligibleRuns = groupRuns.size();
            row.tasks = (int) groupRuns.stream().map(RunObservation::taskId).distinct().count();
            ComparisonReport.MetricEstimate success = byGroup.get(group).get(MetricCatalog.SUCCESS_RATE);
            row.matchedTasks = success == null || success.matchedTasks == null ? 0 : success.matchedTasks;
            row.coverage = success == null ? null : success.adjustedAvailable && report.support.sharedStrata > 0
                    ? 100.0 * row.matchedTasks / Math.max(1, report.dataset.uniqueTasks)
                    : null;
            row.lowEvidence = row.matchedTasks < query.minTasks || row.eligibleRuns < query.minRuns;
            row.metrics = byGroup.get(group);
            if (row.lowEvidence) {
                report.warnings.add("Low evidence for " + group + ": " + row.matchedTasks + " matched tasks, "
                        + row.eligibleRuns + " eligible runs.");
            }
            report.groups.add(row);
        }

        report.dataset.matchedCoverage = report.support.coveragePct == null ? 0 : report.support.coveragePct / 100.0;
        if ("pairwise".equalsIgnoreCase(query.commonSupport)) {
            report.warnings.add("Pairwise matching is not used for the global ranking. Intersection common support is the default.");
        }
        return report;
    }

    private MetricComputation computeMetric(
            List<RunObservation> eligible,
            MetricSpec spec,
            Dimension compare,
            List<Dimension> controls,
            Weighting weighting,
            ComparisonQuery query,
            List<String> groups
    ) {
        List<RunObservation> metricRuns = new ArrayList<>();
        for (RunObservation run : eligible) {
            if (spec.successOnly() && !run.successful()) {
                continue;
            }
            if (run.value(spec) == null) {
                continue;
            }
            metricRuns.add(run);
        }
        Map<String, Map<String, List<RunObservation>>> nested = new LinkedHashMap<>();
        Set<String> allStrata = new LinkedHashSet<>();
        for (String group : groups) {
            nested.put(group, new LinkedHashMap<>());
        }
        for (RunObservation run : metricRuns) {
            String group = run.groupKey(compare);
            if (!nested.containsKey(group)) {
                continue;
            }
            String stratum = run.stratumKey(controls);
            allStrata.add(stratum);
            nested.get(group).computeIfAbsent(stratum, ignored -> new ArrayList<>()).add(run);
        }
        Set<String> shared = new LinkedHashSet<>(allStrata);
        if (!"none".equalsIgnoreCase(query.commonSupport)) {
            for (String group : groups) {
                if (nested.get(group).isEmpty()) {
                    continue;
                }
                shared.retainAll(nested.get(group).keySet());
            }
        }
        Map<String, Double> weights = weights(shared, nested, weighting, query, controls);
        List<ComparisonReport.StratumWeight> weightRows = new ArrayList<>();
        for (Map.Entry<String, Double> entry : weights.entrySet()) {
            ComparisonReport.StratumWeight row = new ComparisonReport.StratumWeight();
            row.key = entry.getKey();
            row.taskId = fieldFromKey(entry.getKey(), "task_id");
            row.category = fieldFromKey(entry.getKey(), "category");
            row.weight = entry.getValue();
            row.groupsPresent = groups.size();
            weightRows.add(row);
        }

        MetricComputation computed = new MetricComputation();
        computed.totalStrata = allStrata.size();
        computed.sharedKeys = shared;
        computed.weights = weightRows;
        int included = 0;
        for (String group : groups) {
            for (String stratum : shared) {
                List<RunObservation> rows = nested.get(group).getOrDefault(stratum, List.of());
                included += rows.size();
            }
        }
        computed.includedAdjusted = included;

        for (String group : groups) {
            List<RunObservation> rawRuns = nested.get(group).values().stream().flatMap(List::stream).toList();
            List<Double> rawValues = rawRuns.stream().map(run -> run.value(spec)).toList();
            ComparisonReport.MetricEstimate estimate = new ComparisonReport.MetricEstimate();
            estimate.id = spec.id();
            estimate.rawN = rawValues.size();
            estimate.rawMean = mean(rawValues);
            estimate.rawMedian = median(rawValues);
            estimate.eligibleRuns = rawValues.size();
            if (shared.isEmpty() || groups.size() < 2) {
                estimate.adjustedAvailable = false;
                estimate.adjustedUnavailableReason = groups.size() < 2
                        ? "Need at least two compared groups."
                        : "No shared strata for this metric.";
            } else {
                double adj = 0;
                List<WeightedValue> empirical = new ArrayList<>();
                int matchedTasks = 0;
                Set<String> tasks = new LinkedHashSet<>();
                int includedGroup = 0;
                for (String stratum : shared) {
                    List<RunObservation> rows = nested.get(group).getOrDefault(stratum, List.of());
                    List<Double> values = rows.stream().map(run -> run.value(spec)).toList();
                    Double stratumMean = mean(values);
                    double weight = weights.getOrDefault(stratum, 0.0);
                    ComparisonReport.StratumValue cell = new ComparisonReport.StratumValue();
                    cell.key = stratum;
                    cell.taskId = fieldFromKey(stratum, "task_id");
                    cell.category = fieldFromKey(stratum, "category");
                    cell.n = values.size();
                    cell.mean = stratumMean;
                    cell.weight = weight;
                    estimate.strata.add(cell);
                    if (stratumMean != null) {
                        adj += weight * stratumMean;
                        includedGroup += values.size();
                        if (cell.taskId != null) {
                            tasks.add(cell.taskId);
                        }
                        for (Double value : values) {
                            empirical.add(new WeightedValue(value, weight / Math.max(1, values.size())));
                        }
                    }
                }
                matchedTasks = tasks.size();
                if (includedGroup == 0) {
                    estimate.adjustedAvailable = false;
                    estimate.adjustedMean = null;
                    estimate.adjustedMedian = null;
                    estimate.adjustedUnavailableReason = "Metric not recorded for this group.";
                    estimate.matchedTasks = 0;
                    estimate.includedAdjusted = 0;
                } else {
                    estimate.adjustedMean = adj;
                    estimate.adjustedMedian = weightedMedian(empirical);
                    estimate.adjustedAvailable = true;
                    estimate.matchedTasks = matchedTasks;
                    estimate.includedAdjusted = includedGroup;
                    estimate.lowEvidence = matchedTasks < query.minTasks || includedGroup < query.minRuns;
                }
            }
            computed.byGroup.put(group, estimate);
        }
        return computed;
    }

    private Map<String, Double> weights(
            Set<String> shared,
            Map<String, Map<String, List<RunObservation>>> nested,
            Weighting weighting,
            ComparisonQuery query,
            List<Dimension> controls
    ) {
        Map<String, Double> weights = new LinkedHashMap<>();
        if (shared.isEmpty()) {
            return weights;
        }
        if (weighting == Weighting.EQUAL_STRATA) {
            double each = 1.0 / shared.size();
            for (String key : shared) {
                weights.put(key, each);
            }
            return weights;
        }
        if (weighting == Weighting.POOLED_OBSERVED) {
            Map<String, Integer> counts = new LinkedHashMap<>();
            int total = 0;
            for (String key : shared) {
                int n = 0;
                for (Map<String, List<RunObservation>> group : nested.values()) {
                    n += group.getOrDefault(key, List.of()).size();
                }
                counts.put(key, n);
                total += n;
            }
            for (String key : shared) {
                weights.put(key, total == 0 ? 0.0 : counts.get(key) / (double) total);
            }
            return normalize(weights);
        }
        Map<String, List<String>> byTask = new LinkedHashMap<>();
        Map<String, String> taskCategory = new LinkedHashMap<>();
        for (String key : shared) {
            String task = fieldFromKey(key, "task_id");
            if (task == null) {
                task = key;
            }
            byTask.computeIfAbsent(task, ignored -> new ArrayList<>()).add(key);
            taskCategory.putIfAbsent(task, fieldFromKey(key, "category"));
        }
        if (weighting == Weighting.HIERARCHICAL || weighting == Weighting.CUSTOM_CATEGORY) {
            Map<String, List<String>> byCategory = new LinkedHashMap<>();
            for (String task : byTask.keySet()) {
                String category = taskCategory.get(task);
                if (category == null) {
                    category = "unknown";
                }
                byCategory.computeIfAbsent(category, ignored -> new ArrayList<>()).add(task);
            }
            Map<String, Double> categoryWeight = new LinkedHashMap<>();
            if (weighting == Weighting.CUSTOM_CATEGORY && query.categoryWeights != null && !query.categoryWeights.isEmpty()) {
                double specified = 0;
                for (String category : byCategory.keySet()) {
                    double value = query.categoryWeights.getOrDefault(category, 0.0);
                    categoryWeight.put(category, value);
                    specified += value;
                }
                if (specified <= 0) {
                    double each = 1.0 / byCategory.size();
                    for (String category : byCategory.keySet()) {
                        categoryWeight.put(category, each);
                    }
                } else {
                    for (String category : byCategory.keySet()) {
                        categoryWeight.put(category, categoryWeight.get(category) / specified);
                    }
                }
            } else {
                double each = 1.0 / byCategory.size();
                for (String category : byCategory.keySet()) {
                    categoryWeight.put(category, each);
                }
            }
            for (Map.Entry<String, List<String>> cat : byCategory.entrySet()) {
                double catW = categoryWeight.get(cat.getKey());
                double taskW = catW / cat.getValue().size();
                for (String task : cat.getValue()) {
                    List<String> strata = byTask.get(task);
                    double each = taskW / strata.size();
                    for (String key : strata) {
                        weights.put(key, each);
                    }
                }
            }
            return normalize(weights);
        }
        double taskW = 1.0 / byTask.size();
        for (Map.Entry<String, List<String>> entry : byTask.entrySet()) {
            double each = taskW / entry.getValue().size();
            for (String key : entry.getValue()) {
                weights.put(key, each);
            }
        }
        return normalize(weights);
    }

    private ComparisonReport.MetricEstimate perSuccess(
            MetricSpec spec,
            ComparisonReport.MetricEstimate resource,
            ComparisonReport.MetricEstimate success
    ) {
        ComparisonReport.MetricEstimate estimate = new ComparisonReport.MetricEstimate();
        estimate.id = spec.id();
        if (resource == null || success == null) {
            estimate.adjustedAvailable = false;
            estimate.adjustedUnavailableReason = "Missing resource or success estimates.";
            return estimate;
        }
        estimate.rawN = resource.rawN;
        estimate.eligibleRuns = resource.eligibleRuns;
        estimate.matchedTasks = resource.matchedTasks;
        estimate.includedAdjusted = resource.includedAdjusted;
        estimate.incomplete = resource.incomplete;
        if (resource.rawMean != null && success.rawMean != null) {
            if (success.rawMean == 0) {
                estimate.unbounded = true;
                estimate.note = "No successful attempts; cost of obtaining a success is unbounded.";
            } else {
                estimate.rawMean = resource.rawMean / success.rawMean;
            }
        }
        if (!resource.adjustedAvailable || !success.adjustedAvailable) {
            estimate.adjustedAvailable = false;
            estimate.adjustedUnavailableReason = resource.adjustedUnavailableReason != null
                    ? resource.adjustedUnavailableReason
                    : success.adjustedUnavailableReason;
            return estimate;
        }
        if (success.adjustedMean == null || success.adjustedMean == 0) {
            estimate.adjustedAvailable = false;
            estimate.unbounded = true;
            estimate.adjustedUnavailableReason = "Standardized success probability is zero; per-success cost is unbounded.";
            return estimate;
        }
        estimate.adjustedMean = resource.adjustedMean / success.adjustedMean;
        estimate.adjustedAvailable = true;
        estimate.note = "Standardized resource consumption divided by standardized success probability over the same shared strata. Not a guaranteed retry cost.";
        estimate.lowEvidence = Boolean.TRUE.equals(resource.lowEvidence) || Boolean.TRUE.equals(success.lowEvidence);
        return estimate;
    }

    private void applyBaseline(
            Map<String, Map<String, ComparisonReport.MetricEstimate>> byGroup,
            List<MetricSpec> specs,
            String baseline,
            ComparisonQuery query
    ) {
        if (baseline == null || !byGroup.containsKey(baseline)) {
            return;
        }
        for (MetricSpec spec : specs) {
            ComparisonReport.MetricEstimate base = byGroup.get(baseline).get(spec.id());
            if (base == null || base.adjustedMean == null || !base.adjustedAvailable) {
                continue;
            }
            for (Map.Entry<String, Map<String, ComparisonReport.MetricEstimate>> entry : byGroup.entrySet()) {
                ComparisonReport.MetricEstimate estimate = entry.getValue().get(spec.id());
                if (estimate == null || estimate.adjustedMean == null || !estimate.adjustedAvailable) {
                    continue;
                }
                estimate.absDiff = estimate.adjustedMean - base.adjustedMean;
                if (MetricCatalog.SUCCESS_RATE.equals(spec.id())) {
                    estimate.percentDiff = estimate.absDiff * 100.0;
                    estimate.relativeToBaseline = base.adjustedMean == 0 ? null : estimate.adjustedMean / base.adjustedMean;
                } else if (spec.ratioOk() && base.adjustedMean > 0 && estimate.adjustedMean > 0) {
                    Double geo = geometricRelative(estimate, base);
                    estimate.relativeToBaseline = geo != null ? geo : estimate.adjustedMean / base.adjustedMean;
                    estimate.percentDiff = (estimate.relativeToBaseline - 1.0) * 100.0;
                }
            }
        }
    }

    private Double geometricRelative(ComparisonReport.MetricEstimate estimate, ComparisonReport.MetricEstimate baseline) {
        Map<String, Double> baseMeans = new LinkedHashMap<>();
        for (ComparisonReport.StratumValue stratum : baseline.strata) {
            if (stratum.taskId != null && stratum.mean != null && stratum.mean > 0) {
                baseMeans.put(stratum.taskId, stratum.mean);
            }
        }
        double logSum = 0;
        double weightSum = 0;
        for (ComparisonReport.StratumValue stratum : estimate.strata) {
            if (stratum.taskId == null || stratum.mean == null || stratum.mean <= 0) {
                continue;
            }
            Double other = baseMeans.get(stratum.taskId);
            if (other == null || other <= 0 || stratum.weight == null || stratum.weight <= 0) {
                continue;
            }
            logSum += stratum.weight * Math.log(stratum.mean / other);
            weightSum += stratum.weight;
        }
        if (weightSum <= 0) {
            return null;
        }
        return Math.exp(logSum / weightSum);
    }

    private void applyBootstrap(
            List<RunObservation> eligible,
            List<MetricSpec> specs,
            Dimension compare,
            List<Dimension> controls,
            Weighting weighting,
            ComparisonQuery query,
            List<String> groups,
            Map<String, Map<String, ComparisonReport.MetricEstimate>> byGroup,
            Set<String> sharedKeys
    ) {
        if (query.bootstrapSamples <= 0 || sharedKeys == null || sharedKeys.size() < 2) {
            for (Map<String, ComparisonReport.MetricEstimate> metrics : byGroup.values()) {
                for (ComparisonReport.MetricEstimate estimate : metrics.values()) {
                    if (estimate.adjustedAvailable && (estimate.matchedTasks == null || estimate.matchedTasks < 2)) {
                        estimate.ciLow = null;
                        estimate.ciHigh = null;
                        if (estimate.note == null) {
                            estimate.note = "Confidence interval omitted: fewer than two matched tasks.";
                        }
                    }
                }
            }
            return;
        }
        for (MetricSpec spec : specs) {
            if (spec.composite()) {
                continue;
            }
            Map<String, Map<String, Double>> taskMeans = new LinkedHashMap<>();
            Map<String, Double> taskWeights = new LinkedHashMap<>();
            for (String group : groups) {
                ComparisonReport.MetricEstimate estimate = byGroup.get(group).get(spec.id());
                if (estimate == null || !estimate.adjustedAvailable) {
                    continue;
                }
                Map<String, Double> means = new LinkedHashMap<>();
                Map<String, Double> weights = new LinkedHashMap<>();
                for (ComparisonReport.StratumValue stratum : estimate.strata) {
                    String task = stratum.taskId == null ? stratum.key : stratum.taskId;
                    if (stratum.mean == null || stratum.weight == null) {
                        continue;
                    }
                    means.merge(task, stratum.weight * stratum.mean, Double::sum);
                    weights.merge(task, stratum.weight, Double::sum);
                }
                Map<String, Double> normalized = new LinkedHashMap<>();
                for (String task : means.keySet()) {
                    double w = weights.getOrDefault(task, 0.0);
                    if (w > 0) {
                        normalized.put(task, means.get(task) / w);
                    }
                }
                taskMeans.put(group, normalized);
                if (taskWeights.isEmpty()) {
                    taskWeights.putAll(weights);
                }
            }
            List<String> tasks = new ArrayList<>(taskWeights.keySet());
            if (tasks.size() < 2) {
                continue;
            }
            Random random = new Random(query.bootstrapSeed);
            Map<String, List<Double>> draws = new LinkedHashMap<>();
            for (String group : groups) {
                draws.put(group, new ArrayList<>());
            }
            for (int i = 0; i < query.bootstrapSamples; i++) {
                Map<String, Integer> counts = new LinkedHashMap<>();
                for (int t = 0; t < tasks.size(); t++) {
                    String task = tasks.get(random.nextInt(tasks.size()));
                    counts.merge(task, 1, Integer::sum);
                }
                for (String group : groups) {
                    Map<String, Double> means = taskMeans.get(group);
                    if (means == null) {
                        continue;
                    }
                    double sum = 0;
                    double wsum = 0;
                    for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                        Double mean = means.get(entry.getKey());
                        if (mean == null) {
                            continue;
                        }
                        double w = entry.getValue();
                        sum += w * mean;
                        wsum += w;
                    }
                    if (wsum > 0) {
                        draws.get(group).add(sum / wsum);
                    }
                }
            }
            for (String group : groups) {
                List<Double> sample = draws.get(group);
                Collections.sort(sample);
                ComparisonReport.MetricEstimate estimate = byGroup.get(group).get(spec.id());
                if (estimate == null || sample.size() < 20) {
                    continue;
                }
                estimate.ciLow = percentile(sample, 0.025);
                estimate.ciHigh = percentile(sample, 0.975);
            }
        }
    }

    private List<RunObservation> select(
            List<RunObservation> runs,
            ComparisonQuery query,
            List<ComparisonReport.ExcludedRow> excluded
    ) {
        Dimension compare = query.dimension();
        Instant from = parseTime(query.from);
        Instant to = parseTime(query.to);
        List<RunObservation> selected = new ArrayList<>();
        for (RunObservation run : runs) {
            if (run.archived() && !query.includeArchived) {
                excluded.add(exclude(run, "archived", compare));
                continue;
            }
            if (run.invalid() && !query.includeInvalid) {
                excluded.add(exclude(run, "invalid", compare));
                continue;
            }
            if (run.skipped()) {
                excluded.add(exclude(run, "never_started", compare));
                continue;
            }
            if (run.active() && !query.includeActive) {
                excluded.add(exclude(run, "in_progress", compare));
                continue;
            }
            if (query.hasFilter(query.agents) && !query.agents.contains(run.agent())) {
                excluded.add(exclude(run, "filter_agent", compare));
                continue;
            }
            if (query.hasFilter(query.languages) && !query.languages.contains(run.language())) {
                excluded.add(exclude(run, "filter_language", compare));
                continue;
            }
            if (query.hasFilter(query.categories) && !query.categories.contains(run.category())) {
                excluded.add(exclude(run, "filter_category", compare));
                continue;
            }
            if (query.hasFilter(query.taskIds) && !query.taskIds.contains(run.taskId())) {
                excluded.add(exclude(run, "filter_task", compare));
                continue;
            }
            if (query.hasFilter(query.models) && !query.models.contains(run.model())) {
                excluded.add(exclude(run, "filter_model", compare));
                continue;
            }
            if (query.hasFilter(query.batchIds) && !query.batchIds.contains(run.experimentId())) {
                excluded.add(exclude(run, "filter_batch", compare));
                continue;
            }
            if (query.hasFilter(query.performanceTracks) && !query.performanceTracks.contains(run.performanceTrack())) {
                excluded.add(exclude(run, "filter_performance_track", compare));
                continue;
            }
            if (from != null && run.createdAt() != null && run.createdAt().isBefore(from)) {
                excluded.add(exclude(run, "filter_date", compare));
                continue;
            }
            if (to != null && run.createdAt() != null && run.createdAt().isAfter(to)) {
                excluded.add(exclude(run, "filter_date", compare));
                continue;
            }
            selected.add(run);
        }
        return selected;
    }

    private String eligibilityReason(RunObservation run, ComparisonQuery query) {
        if (run.infrastructure() && !query.includeInfrastructure) {
            return "infrastructure";
        }
        String outcome = query.outcome == null ? "all" : query.outcome.toLowerCase();
        if ("successful".equals(outcome) || "success".equals(outcome)) {
            return run.successful() ? null : "outcome_not_success";
        }
        if ("failed".equals(outcome) || "failure".equals(outcome)) {
            return run.successful() ? "outcome_not_failure" : null;
        }
        return null;
    }

    private void fillDataset(
            ComparisonReport report,
            List<RunObservation> all,
            List<RunObservation> selected,
            List<RunObservation> eligible
    ) {
        ComparisonReport.DatasetSummary d = report.dataset;
        d.totalRuns = all.size();
        d.selectedRuns = selected.size();
        d.successfulRuns = (int) selected.stream().filter(RunObservation::successful).count();
        d.failedRuns = (int) selected.stream().filter(run -> run.success() != null && run.success() == 0).count();
        d.invalidRuns = (int) all.stream().filter(RunObservation::invalid).count();
        d.infrastructureRuns = (int) all.stream().filter(RunObservation::infrastructure).count();
        d.archivedRuns = (int) all.stream().filter(RunObservation::archived).count();
        d.inProgressRuns = (int) all.stream().filter(RunObservation::active).count();
        d.uniqueTasks = (int) selected.stream().map(RunObservation::taskId).distinct().count();
        d.uniqueAgents = (int) selected.stream().map(RunObservation::agent).distinct().count();
        d.uniqueLanguages = (int) selected.stream().map(RunObservation::language).distinct().count();
        d.uniqueTaskTypes = (int) selected.stream().map(RunObservation::category).distinct().count();
        Set<String> observed = selected.stream()
                .map(run -> run.agent() + "|" + run.language() + "|" + run.category())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        d.observedCombinations = observed.size();
        int expected = Math.max(1, d.uniqueAgents) * Math.max(1, d.uniqueLanguages) * Math.max(1, d.uniqueTaskTypes);
        d.missingCombinations = Math.max(0, expected - observed.size());
    }

    private void fillCombinations(
            ComparisonReport report,
            List<RunObservation> selected,
            List<RunObservation> eligible,
            Dimension compare,
            List<Dimension> controls
    ) {
        Map<String, List<RunObservation>> buckets = new LinkedHashMap<>();
        for (RunObservation run : selected) {
            String key = run.agent() + "|" + run.language() + "|" + run.category();
            buckets.computeIfAbsent(key, ignored -> new ArrayList<>()).add(run);
        }
        Set<String> agents = selected.stream().map(RunObservation::agent).collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> languages = selected.stream().map(RunObservation::language).collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> categories = selected.stream().map(RunObservation::category).collect(Collectors.toCollection(LinkedHashSet::new));
        for (String agent : agents) {
            for (String language : languages) {
                for (String category : categories) {
                    String key = agent + "|" + language + "|" + category;
                    List<RunObservation> rows = buckets.getOrDefault(key, List.of());
                    if (rows.isEmpty()) {
                        ComparisonReport.MissingCombination missing = new ComparisonReport.MissingCombination();
                        missing.agent = agent;
                        missing.language = language;
                        missing.category = category;
                        missing.reason = "No runs for this observed agent × language × task type combination.";
                        report.support.missing.add(missing);
                        continue;
                    }
                    ComparisonReport.CombinationRow row = new ComparisonReport.CombinationRow();
                    row.agent = agent;
                    row.language = language;
                    row.category = category;
                    row.runs = rows.size();
                    row.taskIds = rows.stream().map(RunObservation::taskId).distinct().sorted().toList();
                    row.tasks = row.taskIds.size();
                    row.successes = (int) rows.stream().filter(RunObservation::successful).count();
                    row.failures = (int) rows.stream().filter(run -> run.success() != null && run.success() == 0).count();
                    row.successRate = row.runs == 0 ? null : row.successes / (double) rows.size();
                    row.eligibleRuns = (int) eligible.stream()
                            .filter(run -> agent.equals(run.agent()) && language.equals(run.language()) && category.equals(run.category()))
                            .count();
                    row.includedAdjusted = 0;
                    report.combinations.add(row);
                }
            }
        }
        report.combinations.sort(Comparator
                .comparing((ComparisonReport.CombinationRow row) -> row.agent)
                .thenComparing(row -> row.language)
                .thenComparing(row -> row.category));
    }

    private void applySharedInclusion(
            ComparisonReport report,
            List<RunObservation> eligible,
            Set<String> shared,
            List<Dimension> controls
    ) {
        Set<String> includedIds = eligible.stream()
                .filter(run -> shared.contains(run.stratumKey(controls)))
                .map(RunObservation::id)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        for (ComparisonReport.CombinationRow row : report.combinations) {
            row.eligibleRuns = (int) eligible.stream()
                    .filter(run -> row.agent.equals(run.agent()) && row.language.equals(run.language()) && row.category.equals(run.category()))
                    .count();
            row.includedAdjusted = (int) eligible.stream()
                    .filter(run -> row.agent.equals(run.agent()) && row.language.equals(run.language()) && row.category.equals(run.category()))
                    .filter(run -> includedIds.contains(run.id()))
                    .count();
        }
        for (ComparisonReport.HeatmapCell cell : report.heatmap) {
            cell.includedAdjusted = (int) eligible.stream()
                    .filter(run -> cell.agent.equals(run.agent()) && cell.language.equals(run.language()))
                    .filter(run -> includedIds.contains(run.id()))
                    .count();
        }
    }

    private void fillHeatmap(ComparisonReport report, List<RunObservation> selected) {
        Map<String, List<RunObservation>> cells = new LinkedHashMap<>();
        Set<String> agents = new LinkedHashSet<>();
        Set<String> languages = new LinkedHashSet<>();
        for (RunObservation run : selected) {
            agents.add(run.agent());
            languages.add(run.language());
            cells.computeIfAbsent(run.agent() + "|" + run.language(), ignored -> new ArrayList<>()).add(run);
        }
        for (String agent : agents) {
            for (String language : languages) {
                List<RunObservation> rows = cells.getOrDefault(agent + "|" + language, List.of());
                ComparisonReport.HeatmapCell cell = new ComparisonReport.HeatmapCell();
                cell.agent = agent;
                cell.language = language;
                cell.runs = rows.size();
                cell.tasks = (int) rows.stream().map(RunObservation::taskId).distinct().count();
                cell.successes = (int) rows.stream().filter(RunObservation::successful).count();
                cell.missing = rows.isEmpty();
                report.heatmap.add(cell);
            }
        }
    }

    private String resolveBaseline(String baseline, List<String> groups) {
        if (baseline != null && groups.contains(baseline)) {
            return baseline;
        }
        return null;
    }

    private ComparisonReport.ExcludedRow exclude(RunObservation run, String reason, Dimension compare) {
        ComparisonReport.ExcludedRow row = new ComparisonReport.ExcludedRow();
        row.runId = run.id();
        row.reason = reason;
        row.group = run.groupKey(compare);
        row.taskId = run.taskId();
        row.language = run.language();
        row.agent = run.agent();
        return row;
    }

    private static String weightingNote(Weighting weighting, List<Dimension> controls) {
        String controlList = controls.stream().map(Dimension::label).collect(Collectors.joining(", "));
        return switch (weighting) {
            case EQUAL_TASK -> "Equal weight per matched benchmark task. Repeated runs improve the stratum estimate but do not increase that task's population weight. Controls: "
                    + controlList + ".";
            case EQUAL_STRATA -> "Equal weight per shared stratum. Controls: " + controlList + ".";
            case HIERARCHICAL -> "Equal weight per task type, then equal weight per task within each type. Controls: " + controlList + ".";
            case CUSTOM_CATEGORY -> "User-specified task-type workload, then equal task weight within each type. Controls: " + controlList + ".";
            case POOLED_OBSERVED -> "One shared reference distribution proportional to pooled run counts in each shared stratum. Controls: "
                    + controlList + ".";
        };
    }

    private static String availabilityNote(MetricSpec spec) {
        if (MetricCatalog.COST.equals(spec.id()) || MetricCatalog.COST_PER_SUCCESS.equals(spec.id())) {
            return "Uses provider-reported USD only. Missing cost stays missing and is never treated as zero. Estimated subscription cost is not used.";
        }
        if (MetricCatalog.LIST_PRICE_CENTS.equals(spec.id())) {
            return "API list-price cents from published per-token rates for the recorded model. Not an invoice. Missing when the model id is unknown or input/output tokens are missing.";
        }
        if (spec.successOnly()) {
            return "Conditional on a successful implementation. Failed attempts are omitted, not scored as zero.";
        }
        if (spec.composite()) {
            return "Resource consumption of eligible attempts divided by success probability over the same population.";
        }
        return null;
    }

    private static Map<String, Double> normalize(Map<String, Double> weights) {
        double sum = weights.values().stream().mapToDouble(Double::doubleValue).sum();
        if (sum <= 0) {
            return weights;
        }
        Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : weights.entrySet()) {
            out.put(entry.getKey(), entry.getValue() / sum);
        }
        return out;
    }

    private static String fieldFromKey(String stratum, String field) {
        if (stratum == null) {
            return null;
        }
        for (String part : stratum.split("\\|")) {
            int eq = part.indexOf('=');
            if (eq > 0 && field.equals(part.substring(0, eq))) {
                return part.substring(eq + 1);
            }
        }
        return null;
    }

    private static Double mean(List<Double> values) {
        List<Double> clean = values.stream().filter(v -> v != null && !v.isNaN()).toList();
        if (clean.isEmpty()) {
            return null;
        }
        return clean.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
    }

    private static Double median(List<Double> values) {
        List<Double> clean = values.stream().filter(v -> v != null && !v.isNaN()).sorted().toList();
        if (clean.isEmpty()) {
            return null;
        }
        int n = clean.size();
        if (n % 2 == 1) {
            return clean.get(n / 2);
        }
        return (clean.get(n / 2 - 1) + clean.get(n / 2)) / 2.0;
    }

    private static Double weightedMedian(List<WeightedValue> values) {
        List<WeightedValue> clean = values.stream()
                .filter(v -> v.value != null && v.weight > 0)
                .sorted(Comparator.comparing(v -> v.value))
                .toList();
        if (clean.isEmpty()) {
            return null;
        }
        double total = clean.stream().mapToDouble(v -> v.weight).sum();
        double cumulative = 0;
        for (WeightedValue value : clean) {
            cumulative += value.weight;
            if (cumulative >= total / 2.0) {
                return value.value;
            }
        }
        return clean.getLast().value;
    }

    private static double percentile(List<Double> sorted, double p) {
        if (sorted.isEmpty()) {
            return Double.NaN;
        }
        double idx = p * (sorted.size() - 1);
        int lo = (int) Math.floor(idx);
        int hi = (int) Math.ceil(idx);
        if (lo == hi) {
            return sorted.get(lo);
        }
        double t = idx - lo;
        return sorted.get(lo) * (1 - t) + sorted.get(hi) * t;
    }

    private static Instant parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Instant.parse(value);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static final class MetricComputation {
        int totalStrata;
        Set<String> sharedKeys = Set.of();
        int includedAdjusted;
        List<ComparisonReport.StratumWeight> weights = List.of();
        Map<String, ComparisonReport.MetricEstimate> byGroup = new LinkedHashMap<>();
    }

    private record WeightedValue(Double value, double weight) {
    }
}
