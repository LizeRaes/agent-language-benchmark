package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.domain.AgentId;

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
