package io.github.lizeraes.alb.analysis.comparison;

import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.experiment.ComparisonBuilderService;
import io.github.lizeraes.alb.experiment.ExperimentLabel;
import io.github.lizeraes.alb.experiment.RunViews;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Service
public class ComparisonOverview {
    public record Parameter(String id, String label, String within) {
        Parameter(String id, String label) { this(id, label, null); }
    }

    public record Value(String key, String label) {}
    public record Sample(String id, String label, String status, boolean included,
                         Map<String, Value> parameters, Map<String, Double> metrics) {}
    public record Candidate(String id, String label, String status, Map<String, Value> parameters) {}
    public record Metric(String id, String label, boolean higherBetter, boolean ratioOk) {}
    public record Report(List<Parameter> parameters, List<Sample> runs, List<Candidate> candidates, List<Metric> metrics,
                         int excludedForTimeout, OverviewSettings analysis, List<String> plannedVariables) {}

    private static final List<Parameter> PARAMETERS = List.of(
            new Parameter("task", "Task"),
            new Parameter("taskFamily", "Task family", "task"),
            new Parameter("taskRevision", "Task revision", "task"),
            new Parameter("evaluator", "Evaluator revision", "task"),
            new Parameter("language", "Language"),
            new Parameter("agent", "Coding agent"),
            new Parameter("model", "Model", "agent"),
            new Parameter("agentSettings", "Agent configuration", "agent"),
            new Parameter("agentVersion", "Agent CLI version", "agent"),
            new Parameter("skill", "Skill"),
            new Parameter("mcp", "MCP server"),
            new Parameter("jdk", "JDK version", "language"),
            new Parameter("otherRuntime", "Python or Node.js runtime", "language"),
            new Parameter("tooling", "Tooling profile"),
            new Parameter("platform", "Platform"));

    private final RunRepository runs;
    private final ComparisonBuilderService builder;
    private final TaskCatalog tasks;
    private final JsonMapper json;

    public ComparisonOverview(RunRepository runs, ComparisonBuilderService builder, TaskCatalog tasks, JsonMapper json) {
        this.runs = runs;
        this.builder = builder;
        this.tasks = tasks;
        this.json = json;
    }

    public Report read(String id) {
        var draft = builder.load(id).draft();
        var members = runs.listRuns(null, null, null, null, null, null, false, id);
        var primary = builder.primaryEvidence(id, members).stream().map(row -> text(row.get("id"))).collect(Collectors.toSet());
        var memberIds = Set.copyOf(runs.comparisonMembers(id));
        var samples = new ArrayList<Sample>();
        var signatures = new HashSet<Map<String, String>>();
        var indexed = ComparisonAnalysisService.indexMetrics(runs.comparisonMetrics(id));
        var metrics = new LinkedHashMap<String, MetricSpec>();
        MetricCatalog.all().stream().filter(spec -> !spec.composite()).forEach(spec -> metrics.put(spec.id(), spec));
        indexed.values().stream().flatMap(values -> values.keySet().stream()).filter(key -> key.startsWith("runtime."))
                .distinct().sorted().forEach(key -> metrics.putIfAbsent(key, MetricCatalog.require(key)));
        for (var row : members) {
            String runId = text(row.get("id"));
            var obs = ComparisonAnalysisService.fromRow(row, indexed.getOrDefault(runId, Map.of())).getFirst();
            boolean eligible = primary.contains(runId) && !RunViews.timedOut(row) && !obs.active() && !obs.skipped() && !obs.invalid()
                    && !obs.infrastructure() && obs.success() != null;
            var numbers = new LinkedHashMap<String, Double>();
            if (eligible) {
                for (var spec : metrics.values()) {
                    Double value = spec.successOnly() && !obs.successful() ? null : obs.value(spec);
                    if (value != null && Double.isFinite(value)) numbers.put(spec.id(), value);
                }
            }
            var parameters = parameters(row);
            samples.add(new Sample(runId, label(row), obs.status(), eligible, parameters, numbers));
            if (eligible) signatures.add(signature(parameters, row));
        }
        var candidates = new ArrayList<Candidate>();
        for (var row : runs.coverageRuns()) {
            String runId = text(row.get("id"));
            if (memberIds.contains(runId) || draft.sources().excluded().contains(runId) || !reusable(row)) continue;
            var parameters = parameters(row);
            if (signatures.contains(signature(parameters, row)) || builder.matchesRecordedPlan(draft.plan(), row)) {
                candidates.add(new Candidate(runId, label(row), text(row.get("status")), parameters));
            }
        }
        var observed = samples.stream().flatMap(sample -> sample.metrics().keySet().stream()).collect(Collectors.toSet());
        var choices = metrics.values().stream()
                .filter(spec -> MetricCatalog.LIST_PRICE_CENTS.equals(spec.id()) || observed.contains(spec.id()))
                .map(spec -> new Metric(spec.id(), spec.label(), spec.higherBetter(), spec.ratioOk())).toList();
        int excludedForTimeout = (int) members.stream().filter(RunViews::timedOut).count();
        var planned = draft.plan() == null ? List.<String>of() : PARAMETERS.stream()
                .map(Parameter::id).filter(OverviewSettings.PLAN_FIELDS::containsKey)
                .filter(parameter -> draft.plan().configurations().stream()
                        .map(configuration -> configuration.parameters().get(OverviewSettings.PLAN_FIELDS.get(parameter)))
                        .distinct().count() > 1).toList();
        return new Report(PARAMETERS, samples, candidates, choices, excludedForTimeout, draft.analysis(), planned);
    }

    private static boolean reusable(Map<String, Object> row) {
        if (RunViews.timedOut(row)) return false;
        String status = text(row.get("status"));
        return "succeeded".equals(status) || ("failed".equals(status) && !"infrastructure".equals(row.get("failure_kind"))
                && (row.get("build_success") != null || Set.of("test_failure", "build_failure").contains(
                        Objects.toString(row.get("failure_category"), ""))));
    }

    private Map<String, String> signature(Map<String, Value> values, Map<String, Object> row) {
        var keys = new LinkedHashMap<String, String>();
        values.forEach((name, value) -> keys.put(name, value.key()));
        keys.put("taskFingerprint", text(RunViews.configuration(row, json).get("taskFingerprint")));
        return keys;
    }

    private Map<String, Value> parameters(Map<String, Object> row) {
        var config = RunViews.configuration(row, json);
        var env = RunViews.environment(row, json);
        String task = text(config.get("taskId"));
        String language = text(config.get("language"));
        String agent = text(config.get("agent"));
        var result = new LinkedHashMap<String, Value>();
        String taskLabel = task == null ? null : tasks.find(task).map(item -> item.title()).orElse(task);
        put(result, "task", task, taskLabel);
        put(result, "taskFamily", text(config.get("taskFamily")), text(config.get("taskFamily")));
        put(result, "evaluator", text(config.get("evaluatorVersion")), text(config.get("evaluatorVersion")));
        String taskVersion = text(config.get("taskVersion"));
        put(result, "taskRevision", taskVersion, taskVersion);
        put(result, "language", language, SkillLabels.languageName(language));
        put(result, "agent", agent, agent == null ? null : agentLabel(agent));
        String model = first(row.get("model_snapshot"), config.get("model"));
        put(result, "model", model, model);
        if (config.get("agentSettings") instanceof Map<?, ?> settings && !settings.isEmpty()) {
            putSettings(result, "agentSettings", settings);
        }
        String cliVersion = text(env.get("agentCliVersion"));
        put(result, "agentVersion", agent == null || cliVersion == null ? null : agent + ":" + cliVersion, cliVersion);
        String skill = SkillLabels.storedId(text(config.get("skillId")));
        if (skill != null) {
            String skillName = first(config.get("skillName"), row.get("skill_name"), skill);
            putVersioned(result, "skill", skill, skillName, first(config.get("skillCommit"), config.get("skillFingerprint")));
        } else if ("disabled".equals(config.get("skillState"))) {
            put(result, "skill", "without", "Without skill");
        }
        String mcp = text(config.get("mcp"));
        if (mcp != null) {
            putVersioned(result, "mcp", mcp, first(config.get("mcpDisplayName"), mcp), text(config.get("mcpFingerprint")));
        } else if (RunViews.mcpDisabled(config)) {
            put(result, "mcp", "without", "Without MCP");
        }
        if ("java".equals(language)) {
            String jdk = RunViews.jdkVersion(row, json);
            put(result, "jdk", jdk, jdk);
        }
        Object runtime = switch (Objects.toString(language, "")) {
            case "python" -> env.get("pythonVersion");
            case "typescript", "javascript" -> env.get("nodeVersion");
            default -> null;
        };
        put(result, "otherRuntime", text(runtime), text(runtime));
        put(result, "tooling", text(config.get("toolingProfile")), text(config.get("toolingProfile")));
        String platform = text(env.get("osName"));
        if (platform != null) {
            String label = String.join(" ", java.util.stream.Stream.of(platform, text(env.get("osVersion")), text(env.get("osArch")))
                    .filter(Objects::nonNull).toList());
            put(result, "platform", label, label);
        }
        return result;
    }

    private void putSettings(Map<String, Value> result, String id, Map<?, ?> settings) {
        var sorted = new TreeMap<String, String>();
        settings.forEach((key, value) -> sorted.put(String.valueOf(key), Objects.toString(value, "")));
        String label = sorted.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining(", "));
        put(result, id, json.writeValueAsString(sorted), label);
    }

    private static void putVersioned(Map<String, Value> result, String id, String key, String label, String revision) {
        put(result, id, revision == null ? key : key + "@" + revision,
                revision == null ? label : label + " · " + revision.substring(0, Math.min(8, revision.length())));
    }

    private static void put(Map<String, Value> result, String id, String key, String label) {
        if (key != null) result.put(id, new Value(key, label));
    }

    private static String agentLabel(String id) {
        try {
            return AgentId.fromId(id).displayName();
        } catch (IllegalArgumentException unknown) {
            return id;
        }
    }

    private static String label(Map<String, Object> row) {
        return ExperimentLabel.runLabel(row.get("batch_number"), row.get("batch_run_number"), row.get("run_number"), text(row.get("id")));
    }

    private static String first(Object... values) {
        for (Object value : values) {
            String text = text(value);
            if (text != null) return text;
        }
        return null;
    }

    private static String text(Object value) {
        if (value == null) return null;
        String text = value.toString().strip();
        return text.isEmpty() || "unavailable".equals(text) || "null".equals(text) ? null : text;
    }
}
