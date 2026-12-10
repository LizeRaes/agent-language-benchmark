package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SkillCatalog {

    private static final Logger log = LoggerFactory.getLogger(SkillCatalog.class);
    private static final Pattern SKILL_ID = Pattern.compile("^[a-z][a-z0-9-]{0,62}$");
    private static final Pattern FRONTMATTER = Pattern.compile("(?s)\\A---\\R(.*?)\\R---\\R?(.*)\\z");

    private final Path skillsDir;

    public SkillCatalog(AlbProperties properties) {
        this.skillsDir = properties.getSkillsDir();
    }

    public Path skillsDir() {
        return skillsDir;
    }

    public List<LanguageSkill> all() {
        List<LanguageSkill> skills = new ArrayList<>();
        for (LanguageId language : LanguageId.values()) {
            skills.addAll(forLanguage(language));
        }
        return skills;
    }

    public List<LanguageSkill> forLanguage(LanguageId language) {
        Path dir = skillsDir.resolve(language.id());
        List<LanguageSkill> skills = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return skills;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path path : stream) {
                parse(language, path).ifPresent(skills::add);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read skills from " + dir, e);
        }
        skills.sort(Comparator.comparing(LanguageSkill::id));
        return skills;
    }

    public Optional<LanguageSkill> find(LanguageId language, String id) {
        String stored = SkillLabels.storedId(id);
        if (stored == null) {
            return Optional.empty();
        }
        return forLanguage(language).stream().filter(skill -> stored.equals(skill.id())).findFirst();
    }

    public LanguageSkill require(LanguageId language, String id) {
        return find(language, id).orElseThrow(() -> new IllegalArgumentException(
                "Unknown " + language.displayName() + " skill: " + id + ". Drop " + language.id() + "/" + id + ".md in " + skillsDir.toAbsolutePath() + "."
        ));
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("directory", skillsDir.toAbsolutePath().toString());
        List<Map<String, Object>> languages = new ArrayList<>();
        for (LanguageId language : LanguageId.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", language.id());
            row.put("label", language.displayName());
            row.put("folder", skillsDir.resolve(language.id()).toString());
            row.put("skills", forLanguage(language).stream().map(LanguageSkill::toMap).toList());
            languages.add(row);
        }
        body.put("languages", languages);
        return body;
    }

    private Optional<LanguageSkill> parse(LanguageId language, Path path) {
        String filename = path.getFileName().toString();
        if (filename.startsWith(".") || filename.equalsIgnoreCase("README.md") || filename.equals(".gitkeep")) {
            return Optional.empty();
        }
        try {
            if (Files.isRegularFile(path) && filename.toLowerCase(Locale.ROOT).endsWith(".md")) {
                String id = filename.substring(0, filename.length() - 3);
                if (!SKILL_ID.matcher(id).matches()) {
                    log.warn("Skipping skill with invalid filename {}", path);
                    return Optional.empty();
                }
                return Optional.of(fromMarkdown(language, id, path, false));
            }
            if (Files.isDirectory(path) && SKILL_ID.matcher(filename).matches()) {
                Path skillFile = path.resolve("SKILL.md");
                if (!Files.isRegularFile(skillFile)) {
                    log.warn("Skipping skill folder {} because SKILL.md is missing", path);
                    return Optional.empty();
                }
                return Optional.of(fromMarkdown(language, filename, skillFile, true));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read skill " + path, e);
        }
        return Optional.empty();
    }

    private LanguageSkill fromMarkdown(LanguageId language, String id, Path markdown, boolean directory) throws IOException {
        String raw = Files.readString(markdown);
        Matcher matcher = FRONTMATTER.matcher(raw);
        String name = titleCase(id);
        String description = "";
        if (matcher.matches()) {
            Map<String, String> fields = parseFrontmatter(matcher.group(1));
            if (fields.containsKey("name") && !fields.get("name").isBlank()) {
                name = fields.get("name").strip();
            }
            if (fields.containsKey("description")) {
                description = fields.get("description").strip();
            }
        }
        Path source = directory ? markdown.getParent() : markdown;
        return new LanguageSkill(language, id, name, description, source, directory);
    }

    private static Map<String, String> parseFrontmatter(String block) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (String line : block.split("\\R")) {
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (value.length() >= 2 && value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"') {
                value = value.substring(1, value.length() - 1);
            }
            fields.put(key, value);
        }
        return fields;
    }

    private static String titleCase(String id) {
        String[] parts = id.split("-");
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            if (part.isBlank()) {
                continue;
            }
            if (!text.isEmpty()) {
                text.append(' ');
            }
            text.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) {
                text.append(part.substring(1));
            }
        }
        return text.toString();
    }
}
