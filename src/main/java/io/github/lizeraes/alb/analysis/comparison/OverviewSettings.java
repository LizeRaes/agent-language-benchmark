package io.github.lizeraes.alb.analysis.comparison;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;
import java.util.Set;

@JsonIgnoreProperties("primary")
public record OverviewSettings(List<String> variables, Boolean poolVersions, Boolean poolJdkVersions, Boolean poolCliVersions,
                               Map<String, List<VersionGroup>> versionGroups) {
    public static final Map<String, String> PLAN_FIELDS = Map.of(
            "task", "taskId", "language", "language", "agent", "agent", "model", "model",
            "skill", "skillId", "mcp", "mcp", "tooling", "toolingProfile");

    public record VersionGroup(List<String> members) {
        public VersionGroup {
            members = members == null ? List.of() : members.stream().distinct().toList();
            if (members.size() < 2 || members.stream().anyMatch(value -> value.isBlank() || value.length() > 200)) {
                throw new IllegalArgumentException("Select at least two recorded versions to pool");
            }
        }
    }

    public OverviewSettings {
        variables = variables == null ? null : variables.stream().distinct().toList();
        versionGroups = versionGroups == null ? Map.of() : Map.copyOf(versionGroups);
        for (var entry : versionGroups.entrySet()) {
            if (!Set.of("jdk", "agentVersion").contains(entry.getKey())) {
                throw new IllegalArgumentException("Only JDK and agent CLI versions can be pooled");
            }
            var members = entry.getValue().stream().flatMap(group -> group.members().stream()).toList();
            if (Set.copyOf(members).size() != members.size()) {
                throw new IllegalArgumentException("A version can only belong to one pool per parameter");
            }
            if ("agentVersion".equals(entry.getKey()) && entry.getValue().stream().anyMatch(group -> group.members().stream()
                    .map(key -> key.split(":", 2)[0]).distinct().count() > 1)) {
                throw new IllegalArgumentException("Pool CLI versions of the same agent");
            }
        }
    }
}
