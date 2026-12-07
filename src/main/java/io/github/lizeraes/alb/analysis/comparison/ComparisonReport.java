package io.github.lizeraes.alb.analysis.comparison;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ComparisonReport {

    public String methodVersion = ComparisonEngine.METHOD_VERSION;
    public String compare;
    public String compareLabel;
    public List<String> controls = new ArrayList<>();
    public String weighting;
    public String weightingNote;
    public String baseline;
    public boolean adjustedAvailable;
    public String adjustedUnavailableReason;
    public DatasetSummary dataset = new DatasetSummary();
    public SupportSummary support = new SupportSummary();
    public List<CombinationRow> combinations = new ArrayList<>();
    public List<HeatmapCell> heatmap = new ArrayList<>();
    public List<GroupResult> groups = new ArrayList<>();
    public List<MetricInfo> metrics = new ArrayList<>();
    public List<StratumWeight> weights = new ArrayList<>();
    public List<ExcludedRow> excluded = new ArrayList<>();
    public List<String> warnings = new ArrayList<>();
    public Map<String, Object> query = new LinkedHashMap<>();
    public List<InteractionPoint> interaction = new ArrayList<>();
    public ParetoView pareto = new ParetoView();
    public GuidelineView guidelines = new GuidelineView();

    public static final class DatasetSummary {
        public int totalRuns;
        public int selectedRuns;
        public int successfulRuns;
        public int failedRuns;
        public int invalidRuns;
        public int infrastructureRuns;
        public int archivedRuns;
        public int inProgressRuns;
        public int uniqueTasks;
        public int uniqueAgents;
        public int uniqueLanguages;
        public int uniqueTaskTypes;
        public int observedCombinations;
        public int missingCombinations;
        public double matchedCoverage;
    }

    public static final class SupportSummary {
        public int selectedRuns;
        public int eligibleRuns;
        public int includedAdjusted;
        public int excludedAdjusted;
        public int totalStrata;
        public int sharedStrata;
        public Double coveragePct;
        public List<String> sharedStratumKeys = new ArrayList<>();
        public List<MissingCombination> missing = new ArrayList<>();
        public Map<String, Integer> exclusionCounts = new LinkedHashMap<>();
    }

    public static final class MissingCombination {
        public String agent;
        public String language;
        public String category;
        public String reason;
    }

    public static final class CombinationRow {
        public String agent;
        public String language;
        public String category;
        public int runs;
        public int tasks;
        public int successes;
        public int failures;
        public Double successRate;
        public int eligibleRuns;
        public int includedAdjusted;
        public List<String> taskIds = new ArrayList<>();
    }

    public static final class HeatmapCell {
        public String agent;
        public String language;
        public int runs;
        public int tasks;
        public int successes;
        public int includedAdjusted;
        public boolean missing;
    }

    public static final class GroupResult {
        public String key;
        public String label;
        public int runs;
        public int eligibleRuns;
        public int tasks;
        public int matchedTasks;
        public Double coverage;
        public boolean lowEvidence;
        public Map<String, MetricEstimate> metrics = new LinkedHashMap<>();
    }

    public static final class MetricEstimate {
        public String id;
        public Double rawMean;
        public Double rawMedian;
        public Integer rawN;
        public Double adjustedMean;
        public Double adjustedMedian;
        public boolean adjustedAvailable;
        public String adjustedUnavailableReason;
        public Double relativeToBaseline;
        public Double percentDiff;
        public Double absDiff;
        public Double ciLow;
        public Double ciHigh;
        public Integer matchedTasks;
        public Integer eligibleRuns;
        public Integer includedAdjusted;
        public boolean unbounded;
        public boolean lowEvidence;
        public boolean incomplete;
        public String note;
        public List<StratumValue> strata = new ArrayList<>();
    }

    public static final class StratumValue {
        public String key;
        public String taskId;
        public String category;
        public int n;
        public Double mean;
        public Double weight;
    }

    public static final class StratumWeight {
        public String key;
        public String taskId;
        public String category;
        public double weight;
        public int groupsPresent;
    }

    public static final class MetricInfo {
        public String id;
        public String label;
        public String family;
        public boolean higherBetter;
        public boolean successOnly;
        public boolean composite;
        public String availabilityNote;
    }

    public static final class ExcludedRow {
        public String runId;
        public String reason;
        public String group;
        public String taskId;
        public String language;
        public String agent;
    }

    public static final class InteractionPoint {
        public String agent;
        public String language;
        public boolean missing;
        public int runs;
        public int successes;
        public int eligibleRuns;
        public int includedAdjusted;
        public int matchedTasks;
        public boolean lowEvidence;
        public Map<String, Double> raw = new LinkedHashMap<>();
        public Map<String, Double> adjusted = new LinkedHashMap<>();
        public Map<String, Integer> nByMetric = new LinkedHashMap<>();
    }

    public static final class ParetoView {
        public String xMetric;
        public String yMetric;
        public String xLabel;
        public String yLabel;
        public String note;
        public List<ParetoPoint> points = new ArrayList<>();
    }

    public static final class ParetoPoint {
        public String agent;
        public String language;
        public String key;
        public Double x;
        public Double y;
        public boolean onFrontier;
        public boolean missing;
        public int matchedTasks;
        public boolean lowEvidence;
    }

    public static final class GuidelineView {
        public List<String> agents = new ArrayList<>();
        public List<String> categories = new ArrayList<>();
        public List<GuidelineProfile> profiles = new ArrayList<>();
    }

    public static final class GuidelineProfile {
        public String id;
        public String label;
        public List<GuidelineCell> cells = new ArrayList<>();
    }

    public static final class GuidelineCell {
        public String profile;
        public String agent;
        public String category;
        public String language;
        public String reason;
        public int matchedTasks;
        public boolean insufficient;
        public boolean lowEvidence;
    }
}
