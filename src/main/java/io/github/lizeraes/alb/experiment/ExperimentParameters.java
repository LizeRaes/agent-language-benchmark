package io.github.lizeraes.alb.experiment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ExperimentParameters {

    public record Definition(String id, String label, String category, String description, String type,
                             boolean supported, String optionsFrom, String defaultValue) {}

    public static final List<Definition> DEFINITIONS = List.of(
            supported("taskId", "Task", "Workload", "Task fixture and its acceptance requirements.", "string", "tasks", null),
            supported("taskFamily", "Task family", "Workload", "Recorded from the selected task.", "string", "task", null),
            supported("taskVersion", "Task revision", "Workload", "Recorded from the selected task.", "string", "task", null),
            supported("language", "Language", "Workload", "Programming language used for this run.", "string", "task languages", "java"),
            supported("agent", "Coding agent", "Coding agent", "CLI executing the task.", "string", "agents", null),
            supported("model", "Model", "Coding agent", "Model choice for the selected agent.", "string", "agent models", "Agent default"),
            supported("agentSettings", "Agent configuration", "Coding agent", "Settings resolved from the agent configuration at launch.", "bundle", "agent settings", null),
            supported("skillId", "Skill", "Skills, tools and instructions", "Select the baseline or individual skills as alternative configurations.", "bundle", "language skills", "Without a skill"),
            supported("toolingProfile", "Tooling profile", "Skills, tools and instructions", "Tooling available to the agent.", "string", "tooling profiles", "baseline"),
            planned("reasoningEffort", "Reasoning effort", "Coding agent"),
            planned("sandbox", "Sandbox permissions", "Coding agent"),
            planned("search", "Search availability", "Coding agent"),
            supported("mcp", "MCP servers", "Skills, tools and instructions", "A local Streamable HTTP MCP server for Codex CLI.", "string", "language MCP servers", "Without MCP"),
            planned("tools", "Additional tools", "Skills, tools and instructions"),
            planned("instructions", "Custom instructions", "Skills, tools and instructions"),
            planned("runtime", "Runtime and version", "Platform"),
            planned("languageFeatures", "Language features", "Platform"),
            planned("buildTool", "Build tool", "Platform"),
            planned("dependencies", "Dependencies", "Platform"),
            planned("executionEnvironment", "Execution environment", "Platform")
    );

    private ExperimentParameters() {}

    public static Map<String, Object> context(List<Map<String, Object>> configurations) {
        List<Map<String, Object>> fixed = new ArrayList<>();
        List<Map<String, Object>> varying = new ArrayList<>();
        List<String> incomplete = new ArrayList<>();
        for (Definition definition : DEFINITIONS) {
            if (!definition.supported()) {
                continue;
            }
            Set<Object> values = new LinkedHashSet<>();
            boolean missing = false;
            for (Map<String, Object> configuration : configurations) {
                Object value = configuration.get(definition.id());
                if ("skillId".equals(definition.id()) && "disabled".equals(configuration.get("skillState"))) {
                    value = "Without a skill";
                }
                if (value == null || "".equals(value)) {
                    missing = true;
                } else {
                    values.add(value);
                }
            }
            if (missing) {
                incomplete.add(definition.label());
            }
            if (!values.isEmpty()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("id", definition.id());
                entry.put("label", definition.label());
                entry.put("values", List.copyOf(values));
                entry.put("incomplete", missing);
                if (values.size() > 1) {
                    varying.add(entry);
                } else if (!missing) {
                    fixed.add(entry);
                }
            }
        }
        return Map.of("fixed", fixed, "varying", varying, "incomplete", incomplete);
    }

    private static Definition supported(String id, String label, String category, String description, String type,
                                        String optionsFrom, String defaultValue) {
        return new Definition(id, label, category, description, type, true, optionsFrom, defaultValue);
    }

    private static Definition planned(String id, String label, String category) {
        return new Definition(id, label, category, "Independent selection is planned.", "configuration", false, null, null);
    }
}
