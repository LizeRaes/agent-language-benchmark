package io.github.lizeraes.alb.analysis.comparison;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public final class ComparisonQuery {

    public String compare = "language";
    public List<String> agents = new ArrayList<>();
    public List<String> languages = new ArrayList<>();
    public List<String> categories = new ArrayList<>();
    public List<String> taskIds = new ArrayList<>();
    public List<String> models = new ArrayList<>();
    public List<String> batchIds = new ArrayList<>();
    public List<String> performanceTracks = new ArrayList<>();
    public String from;
    public String to;
    public List<String> controls = new ArrayList<>();
    public List<String> metrics = new ArrayList<>();
    public String weighting = Weighting.EQUAL_TASK.id();
    public Map<String, Double> categoryWeights = new LinkedHashMap<>();
    public String baseline;
    public String outcome = "all";
    public String commonSupport = "intersection";
    public boolean includeInvalid;
    public boolean includeArchived;
    public boolean includeInfrastructure;
    public boolean includeActive;
    public int minTasks = 3;
    public int minRuns = 5;
    public long bootstrapSeed = 42L;
    public int bootstrapSamples = 400;

    public Dimension dimension() {
        return Dimension.fromId(compare);
    }

    public Weighting weighting() {
        return Weighting.fromId(weighting);
    }

    public List<MetricSpec> metricSpecs() {
        if (metrics == null || metrics.isEmpty()) {
            return MetricCatalog.defaults();
        }
        List<MetricSpec> specs = new ArrayList<>();
        for (String id : metrics) {
            specs.add(MetricCatalog.require(id));
        }
        return specs;
    }

    public List<Dimension> resolvedControls() {
        Dimension compareDim = dimension();
        List<Dimension> resolved = new ArrayList<>();
        if (controls == null || controls.isEmpty()) {
            resolved.addAll(Dimension.suggestedControls(compareDim));
        } else {
            for (String id : controls) {
                Dimension control = Dimension.fromId(id);
                if (control != compareDim && !resolved.contains(control)) {
                    resolved.add(control);
                }
            }
        }
        resolved.remove(compareDim);
        if ((weighting() == Weighting.EQUAL_TASK || weighting() == Weighting.HIERARCHICAL
                || weighting() == Weighting.CUSTOM_CATEGORY)
                && compareDim != Dimension.TASK
                && !resolved.contains(Dimension.TASK)) {
            resolved.add(Dimension.TASK);
        }
        if (resolved.contains(Dimension.TASK)) {
            resolved.remove(Dimension.TASK_TYPE);
        }
        return List.copyOf(resolved);
    }

    public boolean hasFilter(List<String> values) {
        return values != null && !values.isEmpty();
    }

    public ComparisonQuery copy() {
        ComparisonQuery copy = new ComparisonQuery();
        copy.compare = compare;
        copy.agents = new ArrayList<>(agents);
        copy.languages = new ArrayList<>(languages);
        copy.categories = new ArrayList<>(categories);
        copy.taskIds = new ArrayList<>(taskIds);
        copy.models = new ArrayList<>(models);
        copy.batchIds = new ArrayList<>(batchIds);
        copy.performanceTracks = new ArrayList<>(performanceTracks);
        copy.from = from;
        copy.to = to;
        copy.controls = new ArrayList<>(controls);
        copy.metrics = new ArrayList<>(metrics);
        copy.weighting = weighting;
        copy.categoryWeights = new LinkedHashMap<>(categoryWeights);
        copy.baseline = baseline;
        copy.outcome = outcome;
        copy.commonSupport = commonSupport;
        copy.includeInvalid = includeInvalid;
        copy.includeArchived = includeArchived;
        copy.includeInfrastructure = includeInfrastructure;
        copy.includeActive = includeActive;
        copy.minTasks = minTasks;
        copy.minRuns = minRuns;
        copy.bootstrapSeed = bootstrapSeed;
        copy.bootstrapSamples = bootstrapSamples;
        return copy;
    }
}
