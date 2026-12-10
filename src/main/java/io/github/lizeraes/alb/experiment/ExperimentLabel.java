package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.LanguageSkill;
import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.LanguageId;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public final class ExperimentLabel {

    private ExperimentLabel() {
    }

    public static String name(ExperimentRequest request, TaskCatalog catalog) {
        return name(request, catalog, 0);
    }

    public static String name(ExperimentRequest request, TaskCatalog catalog, int batchNumber) {
        if (request != null && request.name() != null && !request.name().isBlank()) {
            return request.name().strip();
        }
        return batchNumber > 0 ? batchName(batchNumber) : summary(request, catalog);
    }

    public static String batchName(int batchNumber) {
        return batchNumber > 0 ? "Batch " + batchNumber : "Batch";
    }

    public static String runLabel(Object batchNumber, Object batchRunNumber, Object globalNumber, String id) {
        int batch = intValue(batchNumber);
        int run = intValue(batchRunNumber);
        if (batch > 0 && run > 0) {
            return "Batch" + batch + "-run" + run;
        }
        int global = intValue(globalNumber);
        if (global > 0) {
            return "run" + global;
        }
        if (id == null || id.isBlank()) {
            return "run";
        }
        return id.length() < 8 ? id : id.substring(0, 8);
    }

    public static int intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static String summary(ExperimentRequest request, TaskCatalog catalog) {
        Map<String, Object> matrix = matrix(request, catalog);
        List<String> parts = new ArrayList<>();
        parts.add(join((List<?>) matrix.get("taskTitles")));
        parts.add(join((List<?>) matrix.get("languageLabels")));
        parts.add(join((List<?>) matrix.get("agentLabels")));
        int reps = ((Number) matrix.get("repetitions")).intValue();
        parts.add(reps == 1 ? "1 run each" : reps + " runs each");
        return parts.stream().filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(" · "));
    }

    public static Map<String, Object> matrix(ExperimentRequest request, TaskCatalog catalog) {
        return matrix(request, catalog, null);
    }

    public static Map<String, Object> matrix(ExperimentRequest request, TaskCatalog catalog, SkillCatalog skills) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (request == null) {
            body.put("taskIds", List.of());
            body.put("taskTitles", List.of());
            body.put("languages", List.of());
            body.put("languageLabels", List.of());
            body.put("agents", List.of());
            body.put("agentLabels", List.of());
            body.put("models", List.of());
            body.put("repetitions", 1);
            body.put("concurrency", 1);
            body.put("runAll", false);
            return body;
        }
        List<String> taskIds = request.taskIds() == null ? List.of() : request.taskIds();
        List<String> languages = request.languages() == null ? List.of() : request.languages();
        List<String> agents = request.agents() == null ? List.of() : request.agents();
        boolean runAll = request.runAll();
        if (runAll || taskIds.isEmpty()) {
            taskIds = catalog.all().stream().map(TaskDefinition::id).toList();
        }
        if (languages.isEmpty()) {
            languages = List.of("java", "python", "typescript");
        }
        if (agents.isEmpty()) {
            agents = List.of("cursor", "codex", "claude-code", "gemini");
        }
        List<String> taskTitles = taskIds.stream()
                .map(id -> catalog.find(id).map(TaskDefinition::title).orElse(id))
                .toList();
        List<String> languageKeys = new ArrayList<>();
        List<String> languageLabels = new ArrayList<>();
        for (String language : languages) {
            List<String> skillIds = request.languageSkills() == null ? List.of() : request.languageSkills().getOrDefault(language, List.of());
            if (skillIds.isEmpty()) {
                skillIds = List.of("");
            }
            for (String skillId : skillIds) {
                String name = skillName(skills, language, skillId);
                languageKeys.add(SkillLabels.variantId(language, skillId));
                languageLabels.add(SkillLabels.display(language, skillId, name));
            }
        }
        List<String> agentLabels = agents.stream().map(ExperimentLabel::agentLabel).toList();
        body.put("taskIds", taskIds);
        body.put("taskTitles", taskTitles);
        body.put("languages", languageKeys);
        body.put("languageLabels", languageLabels);
        body.put("agents", agents);
        body.put("agentLabels", agentLabels);
        body.put("models", request.models() == null ? List.of() : request.models());
        body.put("repetitions", Math.max(1, request.repetitions()));
        body.put("concurrency", Math.max(1, request.concurrency()));
        body.put("runAll", runAll);
        return body;
    }

    private static String join(List<?> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        return values.stream().map(String::valueOf).collect(Collectors.joining(", "));
    }

    private static String skillName(SkillCatalog skills, String language, String skillId) {
        if (skills == null || SkillLabels.isWithout(skillId)) {
            return null;
        }
        try {
            return skills.find(LanguageId.fromId(language), skillId).map(LanguageSkill::name).orElse(skillId);
        } catch (Exception e) {
            return skillId;
        }
    }

    private static String agentLabel(String id) {
        try {
            return AgentId.fromId(id).displayName();
        } catch (Exception e) {
            return id;
        }
    }
}
