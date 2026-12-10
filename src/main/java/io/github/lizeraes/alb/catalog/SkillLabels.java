package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.domain.LanguageId;

public final class SkillLabels {

    public static final String WITHOUT = "without";

    private SkillLabels() {
    }

    public static boolean isWithout(String skillId) {
        return skillId == null || skillId.isBlank() || WITHOUT.equalsIgnoreCase(skillId);
    }

    public static String storedId(String skillId) {
        return isWithout(skillId) ? null : skillId.strip();
    }

    public static String variantId(String language, String skillId) {
        String base = language == null ? "" : language.strip();
        String skill = storedId(skillId);
        return skill == null ? base : base + "+" + skill;
    }

    public static String display(String language, String skillId, String skillName) {
        String languageName = languageName(language);
        if (isWithout(skillId)) {
            return languageName;
        }
        String name = skillName != null && !skillName.isBlank() ? skillName.strip() : storedId(skillId);
        return languageName + " + " + name;
    }

    public static String languageName(String language) {
        if (language == null || language.isBlank()) {
            return "";
        }
        String base = language.contains("+") ? language.substring(0, language.indexOf('+')) : language;
        try {
            return LanguageId.fromId(base).displayName();
        } catch (Exception e) {
            return base;
        }
    }

    public static String baseLanguage(String variant) {
        if (variant == null) {
            return "";
        }
        int plus = variant.indexOf('+');
        return plus < 0 ? variant : variant.substring(0, plus);
    }

    public static String skillFromVariant(String variant) {
        if (variant == null) {
            return null;
        }
        int plus = variant.indexOf('+');
        return plus < 0 ? null : variant.substring(plus + 1);
    }
}
