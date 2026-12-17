package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.domain.AgentId;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

public final class RunViews {

    private RunViews() {
    }

    public static Map<String, Object> decorate(Map<String, Object> run) {
        String language = string(run.get("language"));
        String skillId = blankToNull(string(run.get("skill_id")));
        String skillName = blankToNull(string(run.get("skill_name")));
        run.put("skillId", skillId);
        run.put("skillName", skillName);
        run.put("languageKey", SkillLabels.variantId(language, skillId));
        run.put("languageLabel", SkillLabels.display(language, skillId, skillName));
        run.put("agentLabel", agentLabel(string(run.get("agent"))));
        return run;
    }

    public static String languageLabel(Map<String, Object> run) {
        return SkillLabels.display(string(run.get("language")), string(run.get("skill_id")), string(run.get("skill_name")));
    }

    public static Map<String, Object> configuration(Map<String, Object> run, JsonMapper mapper) {
        Map<String, Object> configuration = readObject(run.get("config_json"), mapper);
        configuration.putIfAbsent("schemaVersion", 1);
        configuration.putIfAbsent("taskId", run.get("task_id"));
        configuration.putIfAbsent("taskFamily", run.get("task_family"));
        configuration.putIfAbsent("taskVersion", run.get("task_version"));
        configuration.putIfAbsent("language", run.get("language"));
        configuration.putIfAbsent("agent", run.get("agent"));
        configuration.putIfAbsent("model", run.get("model"));
        if ("agent_default".equals(configuration.get("modelState"))) {
            configuration.put("model", "Agent default");
        }
        configuration.putIfAbsent("skillId", run.get("skill_id"));
        configuration.putIfAbsent("skillState", configuration.get("skillId") == null ? "unknown" : "recorded");
        configuration.putIfAbsent("toolingProfile", run.get("tooling_profile"));
        return configuration;
    }

    public static List<Map<String, Object>> artifacts(List<Map<String, Object>> rows) {
        return rows.stream().<Map<String, Object>>map(row -> {
            Map<String, Object> reference = new LinkedHashMap<>(row);
            reference.put("available", row.get("bytes") != null && row.get("sha256") != null);
            return reference;
        }).toList();
    }

    public static Map<String, Object> environment(Map<String, Object> run, JsonMapper mapper) {
        return readObject(run.get("environment_json"), mapper);
    }

    public static String jdkVersion(Map<String, Object> run, JsonMapper mapper) {
        var environment = environment(run, mapper);
        String compiler = blankToNull(string(environment.get("jdkVersion")));
        return compiler != null ? compiler : blankToNull(string(environment.get("javaVersion")));
    }

    public static boolean timedOut(Map<String, Object> run) {
        return "timed_out".equals(run.get("status")) || "timed_out".equals(run.get("batch_status"));
    }

    public static boolean mcpDisabled(Map<String, Object> configuration) {
        return blankToNull(string(configuration.get("mcp"))) == null
                && ("disabled".equals(configuration.get("mcpState"))
                    || configuration.get("schemaVersion") instanceof Number version && version.intValue() >= 2);
    }

    public static Map<String, Object> inputParameters(Map<String, Object> configuration) {
        Map<String, Object> inputs = new LinkedHashMap<>(configuration);
        List.of("schemaVersion", "historical", "historicalCuration", "benchmarkVersion", "frameworkRevision", "taskFingerprint",
                "skillFingerprint", "promptFingerprint", "evaluatorVersion").forEach(inputs::remove);
        return inputs;
    }

    public static Map<String, Object> provenance(Map<String, Object> run, Map<String, Object> configuration, JsonMapper mapper) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("runSchemaVersion", configuration.get("schemaVersion"));
        values.put("historical", configuration.get("historical"));
        values.put("historicalCuration", configuration.get("historicalCuration"));
        values.put("runId", run.get("id"));
        values.put("sourceBatchId", run.get("experiment_id"));
        values.put("repetition", run.get("attempt_number"));
        values.put("createdAt", run.get("created_at"));
        values.put("startedAt", run.get("started_at"));
        values.put("finishedAt", run.get("finished_at"));
        values.put("resolvedModel", run.get("model_snapshot"));
        values.put("frameworkVersion", configuration.get("benchmarkVersion"));
        values.put("frameworkRevision", configuration.get("frameworkRevision"));
        values.put("taskFingerprint", configuration.get("taskFingerprint"));
        values.put("skillFingerprint", configuration.get("skillFingerprint"));
        values.put("skillCommit", configuration.get("skillCommit"));
        values.put("skillSourceId", configuration.get("skillSourceId"));
        values.put("skillPath", configuration.get("skillPath"));
        values.put("skillComponents", configuration.get("skillComponents"));
        values.put("promptFingerprint", configuration.get("promptFingerprint"));
        values.put("evaluatorRevision", configuration.get("evaluatorVersion"));
        values.put("environment", readObject(run.get("environment_json"), mapper));
        return values;
    }

    public static List<Map<String, Object>> provenanceVariation(List<Map<String, Object>> runs, JsonMapper mapper) {
        Map<String, LinkedHashSet<Object>> values = new LinkedHashMap<>();
        for (Map<String, Object> run : runs) {
            var input = configuration(run, mapper);
            var environment = readObject(run.get("environment_json"), mapper);
            values.computeIfAbsent("Model snapshot", key -> new LinkedHashSet<>()).add(run.get("model_snapshot"));
            values.computeIfAbsent("Task revision", key -> new LinkedHashSet<>()).add(input.get("taskVersion"));
            values.computeIfAbsent("Evaluator revision", key -> new LinkedHashSet<>()).add(input.get("evaluatorVersion"));
            values.computeIfAbsent("Java runtime", key -> new LinkedHashSet<>()).add(environment.get("javaVersion"));
            values.computeIfAbsent("Python runtime", key -> new LinkedHashSet<>()).add(environment.get("pythonVersion"));
            values.computeIfAbsent("Node runtime", key -> new LinkedHashSet<>()).add(environment.get("nodeVersion"));
            values.computeIfAbsent("Agent CLI version", key -> new LinkedHashSet<>()).add(environment.get("agentCliVersion"));
        }
        List<Map<String, Object>> differences = new ArrayList<>();
        values.forEach((label, unique) -> {
            boolean missing = unique.remove(null);
            missing |= unique.remove("");
            if (unique.size() > 1 || missing) {
                differences.add(Map.of("label", label, "values", List.copyOf(unique), "incomplete", missing));
            }
        });
        return differences;
    }

    static Map<String, Object> readObject(Object value, JsonMapper mapper) {
        if (value != null) {
            try {
                Map<String, Object> parsed = mapper.readValue(String.valueOf(value), new TypeReference<>() {});
                if (parsed != null) {
                    return new LinkedHashMap<>(parsed);
                }
            } catch (Exception ignored) {
                // Older rows can lack valid JSON. Preserve their indexed fields through the fallback.
            }
        }
        return new LinkedHashMap<>();
    }

    private static String agentLabel(String id) {
        try {
            return AgentId.fromId(id).displayName();
        } catch (Exception e) {
            return id;
        }
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() || "null".equals(value) ? null : value;
    }
}
