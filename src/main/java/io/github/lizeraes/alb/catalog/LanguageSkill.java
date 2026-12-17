package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.domain.LanguageId;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public record LanguageSkill(
        LanguageId language,
        String id,
        String name,
        String description,
        Path source,
        boolean directory,
        GitSkillImport.Source git
) {
    public static final String CODEX_RULES = ".benchmark-codex-rules";

    public String invocationName() {
        return name != null && name.matches("[a-z0-9][a-z0-9-]{0,63}") ? name : workspaceDirectory();
    }

    public String workspaceDirectory() {
        if (git != null && !".".equals(git.path())) {
            String basename = Path.of(git.path()).getFileName().toString().replaceFirst("(?i)\\.md$", "");
            if ("SKILL".equalsIgnoreCase(basename) && Path.of(git.path()).getParent() != null) {
                basename = Path.of(git.path()).getParent().getFileName().toString();
            }
            if (basename.matches("[a-z0-9][a-z0-9-]{0,63}") && !"SKILL".equalsIgnoreCase(basename)) return basename;
        }
        return id;
    }

    public LanguageSkill(LanguageId language, String id, String name, String description, Path source, boolean directory) {
        this(language, id, name, description, source, directory, null);
    }

    public Map<String, Object> provenance() {
        if (git == null) return Map.of();
        Map<String, Object> values = new LinkedHashMap<>(Map.of(
                "skillCommit", git.commit(), "skillSourceId", git.sourceId(), "skillPath", git.path()));
        if (git.rulesPath() != null && !git.rulesPath().isBlank()) values.put("skillRulesPath", git.rulesPath());
        return values;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("id", id);
        value.put("language", language.id());
        value.put("name", name);
        value.put("invocationName", invocationName());
        value.put("description", description == null ? "" : description);
        value.put("filename", directory ? id + "/SKILL.md" : id + ".md");
        value.putAll(provenance());
        return value;
    }
}
