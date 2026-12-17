package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.execution.WorkspaceService;
import io.github.lizeraes.alb.security.SecretRedactor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

@Service
public class GitSkillImport {
    static final String REMOVED = ".removed";
    private final Path directory;
    private final JsonMapper json;
    private final SkillCatalog skills;
    private final WorkspaceService workspaces;

    public GitSkillImport(AlbProperties properties, JsonMapper json, SkillCatalog skills, WorkspaceService workspaces) {
        directory = directory(properties);
        this.json = json;
        this.skills = skills;
        this.workspaces = workspaces;
    }

    static Path directory(AlbProperties properties) {
        return properties.getPrivateDir().resolve("git-skills");
    }

    public record Source(String repository, String ref, String path, String commit, String sourceId, String rulesPath) {}

    public synchronized LanguageSkill importSkill(LanguageId language, String repository, String ref, String skillPath, String ruleFile) {
        URI url;
        try {
            url = URI.create(Objects.toString(repository, "").strip());
        } catch (IllegalArgumentException badUrl) {
            throw new IllegalArgumentException("Enter an HTTPS Git repository URL");
        }
        if (!"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null || url.getUserInfo() != null
                || url.getQuery() != null || url.getFragment() != null || !url.toString().equals(SecretRedactor.redact(url.toString()))) {
            throw new IllegalArgumentException("Enter an HTTPS Git repository URL without embedded credentials, query or fragment");
        }

        String requestedRef = ref == null || ref.isBlank() ? "HEAD" : ref.strip();
        if (!requestedRef.matches("[a-zA-Z0-9_][a-zA-Z0-9._/-]{0,254}") || requestedRef.contains("..")
                || !requestedRef.equals(SecretRedactor.redact(requestedRef))) {
            throw new IllegalArgumentException("Enter a branch, tag or full commit hash");
        }
        String requestedPath = Objects.toString(skillPath, "").strip();
        if (!requestedPath.isBlank() && (!safeRelative(requestedPath) || !requestedPath.equals(SecretRedactor.redact(requestedPath)))) {
            throw new IllegalArgumentException("Enter a skill file or folder path relative to the repository");
        }

        String rulesPath = Objects.toString(ruleFile, "").strip();
        if (!rulesPath.isBlank() && (!safeRelative(rulesPath) || !rulesPath.matches("[\\w./-]+\\.rules")
                || !rulesPath.equals(SecretRedactor.redact(rulesPath)))) {
            throw new IllegalArgumentException("Enter the repository-relative path to the reviewed Codex .rules file");
        }

        Path temp = null;
        try {
            Files.createDirectories(directory);
            temp = Files.createTempDirectory(directory, ".import-");
            Path git = Files.createDirectory(temp.resolve("repository"));
            Path output = temp.resolve("git-output");
            String commit = fetch(git, output, url.toASCIIString(), requestedRef);
            String relative = requestedPath.isBlank() ? discoverSkill(git, output, commit) : requestedPath;
            String source = url.toASCIIString() + "\n" + relative;
            if (!rulesPath.isBlank()) source += "\n" + rulesPath;
            String sourceId = "git-" + hash(source).substring(0, 32);
            String id = "git-" + hash(sourceId + "\n" + commit).substring(0, 32);
            Path destination = directory.resolve(language.id()).resolve(id);
            var metadata = new Source(url.toASCIIString(), requestedRef, relative, commit, sourceId, rulesPath);
            if (!Files.isDirectory(destination)) {
                Path snapshot = Files.createDirectory(temp.resolve("snapshot"));
                Path bundle = Files.createDirectory(snapshot.resolve("bundle"));
                exportSkill(git, output, commit, relative, bundle);
                if (!rulesPath.isBlank()) exportRules(git, output, commit, rulesPath, bundle);
                json.writeValue(snapshot.resolve("source.json").toFile(), metadata);
                Files.createDirectories(destination.getParent());
                Files.move(snapshot, destination, StandardCopyOption.ATOMIC_MOVE);
            } else {
                Path saved = destination.resolve("source.json");
                var existing = json.readValue(saved.toFile(), Source.class);
                if (!requestedRef.equals(existing.ref())) {
                    Path updated = temp.resolve("source.json");
                    json.writeValue(updated.toFile(), metadata);
                    Files.move(updated, saved, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            Files.deleteIfExists(destination.resolve(REMOVED));
            return skills.require(language, id);
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to save the Git skill snapshot");
        } finally {
            workspaces.deleteQuietly(temp);
        }
    }

    public LanguageSkill refresh(LanguageId language, String id) {
        var skill = skills.require(language, id);
        var source = skill.git();
        if (source == null) throw new IllegalArgumentException("Choose an imported Git skill");
        return importSkill(language, source.repository(), source.ref(), source.path(), source.rulesPath());
    }

    public String testFetch(LanguageId language, String id) {
        var source = skills.require(language, id).git();
        if (source == null) throw new IllegalArgumentException("Choose an imported Git skill");
        Path temp = null;
        try {
            temp = Files.createTempDirectory(directory, ".test-");
            return fetch(Files.createDirectory(temp.resolve("repository")), temp.resolve("git-output"),
                    source.repository(), source.ref());
        } catch (IOException failure) {
            throw new IllegalStateException("Could not test access to the Git skill");
        } finally {
            workspaces.deleteQuietly(temp);
        }
    }

    private String fetch(Path git, Path output, String repository, String ref) throws IOException {
        git(git, output, "init", "--bare", "--quiet");
        git(git, output, "fetch", "--no-tags", "--depth=1", "--quiet", "--", repository, ref);
        String commit = git(git, output, "rev-parse", "FETCH_HEAD^{commit}").strip();
        if (!commit.matches("[a-f0-9]{40}|[a-f0-9]{64}")) throw new IllegalStateException("Git did not return a full commit hash");
        return commit;
    }

    public synchronized void remove(LanguageId language, String id) {
        var skill = skills.require(language, id);
        if (skill.git() == null) throw new IllegalArgumentException("Choose an imported Git skill");
        try {
            Files.writeString(directory.resolve(language.id()).resolve(skill.id()).resolve(REMOVED), "");
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to remove the skill from the picker", failure);
        }
    }

    private static String discoverSkill(Path git, Path output, String commit) throws IOException {
        String files = git(git, output, "ls-tree", "-r", "-z", "--name-only", commit);
        var found = java.util.Arrays.stream(files.split("\u0000"))
                .filter(path -> path.equals("SKILL.md") || path.endsWith("/SKILL.md")).toList();
        if (found.contains("SKILL.md")) return ".";
        if (found.size() == 1) return found.getFirst().substring(0, found.getFirst().lastIndexOf('/'));
        if (found.isEmpty()) throw new IllegalArgumentException("The repository has no SKILL.md. Enter the path to a Markdown skill file.");
        throw new IllegalArgumentException("Choose a skill folder: " + String.join(", ", found.stream().limit(8).toList()));
    }

    private static void exportRules(Path git, Path output, String commit, String path, Path bundle) throws IOException {
        String entry = git(git, output, "--literal-pathspecs", "ls-tree", "-r", "-z", commit, "--", path);
        if (!entry.startsWith("100644 blob ") && !entry.startsWith("100755 blob ")) {
            throw new IllegalArgumentException("The reviewed rules file is missing or is not a regular file");
        }
        String object = entry.substring(0, entry.indexOf('\t')).split(" ")[2];
        if (Long.parseLong(git(git, output, "cat-file", "-s", object).strip()) > 100_000) {
            throw new IllegalArgumentException("The rules file is too large");
        }
        Path target = Files.createDirectory(bundle.resolve(LanguageSkill.CODEX_RULES)).resolve(Path.of(path).getFileName());
        runGit(git, target, "cat-file", "blob", object);
        Files.readString(target);
    }

    private void exportSkill(Path git, Path output, String commit, String path, Path bundle) throws IOException {
        boolean root = ".".equals(path);
        boolean markdownFile = path.toLowerCase(java.util.Locale.ROOT).endsWith(".md");
        String listing = root ? git(git, output, "ls-tree", "-r", "-z", commit)
                : git(git, output, "--literal-pathspecs", "ls-tree", "-r", "-z", commit, "--", path);
        int files = 0;
        long totalBytes = 0;
        for (String item : listing.split("\u0000")) {
            if (item.isEmpty()) continue;
            int tab = item.indexOf('\t');
            String candidate = item.substring(tab + 1);
            if (markdownFile ? !candidate.equals(path) : !root && !candidate.startsWith(path + "/")) continue;
            String name = markdownFile ? "SKILL.md" : root ? candidate : candidate.substring(path.length() + 1);
            String[] entry = item.substring(0, tab).split(" ");
            if (!safeRelative(name) || !"blob".equals(entry[1]) || !List.of("100644", "100755").contains(entry[0])) {
                throw new IllegalArgumentException("A skill bundle must use regular files and folders");
            }
            long size = Long.parseLong(git(git, output, "cat-file", "-s", entry[2]).strip());
            totalBytes += size;
            if (++files > 250 || totalBytes > 5_000_000) throw new IllegalArgumentException("Select a smaller skill folder");
            if (name.equals(LanguageSkill.CODEX_RULES) || name.startsWith(LanguageSkill.CODEX_RULES + "/")) {
                throw new IllegalArgumentException("The skill bundle uses a reserved folder name");
            }
            Path file = bundle.resolve(name);
            Files.createDirectories(file.getParent());
            runGit(git, file, "cat-file", "blob", entry[2]);
            if ("100755".equals(entry[0])) file.toFile().setExecutable(true, true);
            Files.readString(file); // Skill bundles use UTF-8, as does the run fingerprint.
        }
        if (!Files.isRegularFile(bundle.resolve("SKILL.md"))) {
            throw new IllegalArgumentException("No SKILL.md found. Enter the path to a Markdown file or its containing skill folder");
        }
    }

    private static boolean safeRelative(String path) {
        return ".".equals(path) || (!path.startsWith("/") && !path.contains("\\") && !path.contains(":")
                && !path.chars().anyMatch(Character::isISOControl) && java.util.Arrays.stream(path.split("/", -1))
                .noneMatch(part -> part.isBlank() || ".".equals(part) || "..".equals(part) || ".git".equalsIgnoreCase(part)));
    }

    private static String git(Path directory, Path output, String... args) throws IOException {
        runGit(directory, output, args);
        return Files.readString(output);
    }

    private static void runGit(Path directory, Path output, String... args) throws IOException {
        var command = new ArrayList<>(List.of("git", "-c", "protocol.allow=never", "-c", "protocol.https.allow=always",
                "-c", "core.hooksPath=/dev/null"));
        command.addAll(List.of(args));
        var process = new ProcessBuilder(command).directory(directory.toFile())
                .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        process.environment().put("GIT_TERMINAL_PROMPT", "0");
        Process git = process.start();
        try {
            if (!git.waitFor(40, TimeUnit.SECONDS) || git.exitValue() != 0) {
                throw new IllegalArgumentException("Git could not read this repository or revision. Check the URL, access and ref.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Git skill import was interrupted");
        } finally {
            if (git.isAlive()) {
                git.descendants().forEach(ProcessHandle::destroyForcibly);
                git.destroyForcibly();
            }
        }
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
