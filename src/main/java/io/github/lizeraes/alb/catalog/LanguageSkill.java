package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.domain.LanguageId;

import java.nio.file.Path;
import java.util.Map;

public record LanguageSkill(
        LanguageId language,
        String id,
        String name,
        String description,
        Path source,
        boolean directory
) {
    public Map<String, Object> toMap() {
        return Map.of(
                "id", id,
                "language", language.id(),
                "name", name,
                "description", description == null ? "" : description,
                "filename", directory ? id + "/SKILL.md" : id + ".md"
        );
    }
}
