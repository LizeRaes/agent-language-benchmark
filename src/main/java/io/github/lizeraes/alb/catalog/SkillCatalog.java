package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.security.SecretRedactor;
import tools.jackson.core.type.TypeReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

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
    private final Path imported;
    private final Path localSkills;
    private final Path displayNames;
    private final JsonMapper json;

    public SkillCatalog(AlbProperties properties) {
        this(properties, JsonMapper.builder().build());
    }

    @Autowired
    public SkillCatalog(AlbProperties properties, JsonMapper json) {
        this.skillsDir = properties.getSkillsDir();
        this.imported = GitSkillImport.directory(properties);
        this.localSkills = properties.getPrivateDir().resolve("skills");
        this.displayNames = properties.getPrivateDir().resolve("skill-display-names.json");
        this.json = json;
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
        List<LanguageSkill> skills = new ArrayList<>();
        readFolder(language, skillsDir.resolve(language.id()), skills);
        Path snapshots = imported.resolve(language.id());
        if (Files.isDirectory(snapshots)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(snapshots, "git-*")) {
                for (Path path : stream) {
                    try {
                        String id = path.getFileName().toString();
                        var metadata = json.readValue(path.resolve("source.json").toFile(), GitSkillImport.Source.class);
                        var skill = fromMarkdown(language, id, path.resolve("bundle/SKILL.md"), true);
                        skills.add(new LanguageSkill(language, id, skill.name(), skill.description(), skill.source(), true, metadata));
                    } catch (IOException | RuntimeException unreadable) {
                        log.warn("Ignoring an unreadable Git skill snapshot");
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("Failed to read imported skills", e);
            }
        }
        readFolder(language, localSkills.resolve(language.id()), skills);
        Map<String, LanguageSkill> unique = new LinkedHashMap<>();
        skills.forEach(skill -> unique.putIfAbsent(skill.id(), skill));
        return unique.values().stream().sorted(Comparator.comparing(LanguageSkill::id)).toList();
    }

    private void readFolder(LanguageId language, Path folder, List<LanguageSkill> items) {
        if (!Files.isDirectory(folder)) return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path path : stream) {
                parse(language, path).ifPresent(items::add);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read skills from " + folder, e);
        }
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
        return snapshot(false);
    }

    public Map<String, Object> describe(LanguageSkill skill, boolean setup) {
        return describe(skill, setup, names());
    }

    private Map<String, Object> describe(LanguageSkill skill, boolean setup, Map<String, String> labels) {
        var row = skill.toMap();
        row.put("name", labels.getOrDefault(nameKey(skill), skill.name()));
        if (setup && skill.git() != null) {
            row.put("repository", skill.git().repository());
            row.put("ref", skill.git().ref());
        }
        return row;
    }

    public String displayName(LanguageSkill skill) {
        return names().getOrDefault(nameKey(skill), skill.name());
    }

    public synchronized void rename(LanguageSkill skill, String name) {
        String label = name == null ? "" : name.strip();
        if (label.length() > 120 || label.contains("\n") || label.contains("\r") || !label.equals(SecretRedactor.redact(label))) {
            throw new IllegalArgumentException("Enter a display name of up to 120 characters without secrets.");
        }
        var labels = new LinkedHashMap<>(names());
        if (label.isBlank()) labels.remove(nameKey(skill));
        else labels.put(nameKey(skill), label);
        Path temp = null;
        try {
            Files.createDirectories(displayNames.getParent());
            temp = Files.createTempFile(displayNames.getParent(), "skill-names-", ".json");
            json.writeValue(temp.toFile(), labels);
            Files.move(temp, displayNames, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not save the skill display name", failure);
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
            }
        }
    }

    private Map<String, String> names() {
        if (!Files.isRegularFile(displayNames)) return Map.of();
        try {
            return json.readValue(Files.readString(displayNames), new TypeReference<>() {});
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read the skill display names", failure);
        }
    }

    private static String nameKey(LanguageSkill skill) {
        return skill.language().id() + "/" + (skill.git() == null ? skill.id() : skill.git().sourceId());
    }

    public Map<String, Object> snapshot(boolean setup) {
        var labels = names();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("directory", skillsDir.toAbsolutePath().toString());
        List<Map<String, Object>> languages = new ArrayList<>();
        for (LanguageId language : LanguageId.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", language.id());
            row.put("label", language.displayName());
            row.put("folder", skillsDir.resolve(language.id()).toString());
            row.put("localFolder", localSkills.resolve(language.id()).toAbsolutePath().normalize().toString());
            row.put("skills", forLanguage(language).stream()
                    .filter(skill -> skill.git() == null || !Files.exists(skill.source().getParent().resolve(GitSkillImport.REMOVED)))
                    .map(skill -> describe(skill, setup, labels)).toList());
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
