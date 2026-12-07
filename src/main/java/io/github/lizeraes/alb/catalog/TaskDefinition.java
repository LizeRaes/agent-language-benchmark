package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.TaskCategory;

import java.nio.file.Path;
import java.util.Map;

public record TaskDefinition(
        String id,
        String family,
        String version,
        TaskCategory category,
        String title,
        String summary,
        String evaluatorVersion,
        Path directory,
        String prompt,
        String specification,
        Map<LanguageId, LanguageTaskSpec> languages,
        TaskPerformanceSpec performance
) {
    public TaskDefinition {
        if (performance == null) {
            performance = TaskPerformanceSpec.defaultsFor(id);
        }
    }
    public LanguageTaskSpec requireLanguage(LanguageId language) {
        LanguageTaskSpec spec = languages.get(language);
        if (spec == null) {
            throw new IllegalArgumentException("Task " + id + " has no definition for " + language.id());
        }
        return spec;
    }

    public Path languageDir(LanguageId language) {
        return directory.resolve("languages").resolve(language.id());
    }
}
