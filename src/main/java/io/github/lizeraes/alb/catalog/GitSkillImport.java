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
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Service
public class GitSkillImport {
    static final String REMOVED = ".removed";
    private static final String SSH_USER = "[a-zA-Z0-9_][a-zA-Z0-9._-]*";
    private static final Pattern SSH_PATH = Pattern.compile("/?[a-zA-Z0-9_~][a-zA-Z0-9._~/+-]*");
    private static final Pattern SCP_REMOTE = Pattern.compile("(?:(?<user>" + SSH_USER
            + ")@)?(?<host>[a-zA-Z0-9][a-zA-Z0-9.-]*):(?<path>" + SSH_PATH + ")");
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
    record Remote(String value, String transport) {}

    public synchronized LanguageSkill importSkill(LanguageId language, String repository, String ref, String skillPath, String ruleFile) {
        Remote remote = parseRemote(repository);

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
            String commit = fetch(git, output, remote, requestedRef);
            String relative = requestedPath.isBlank() ? discoverSkill(git, output, commit) : requestedPath;
            String source = remote.value() + "\n" + relative;
            if (!rulesPath.isBlank()) source += "\n" + rulesPath;
            String sourceId = "git-" + hash(source).substring(0, 32);
            String id = "git-" + hash(sourceId + "\n" + commit).substring(0, 32);
            Path destination = directory.resolve(language.id()).resolve(id);
            var metadata = new Source(remote.value(), requestedRef, relative, commit, sourceId, rulesPath);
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
                    parseRemote(source.repository()), source.ref());
        } catch (IOException failure) {
            throw new IllegalStateException("Could not test access to the Git skill");
        } finally {
            workspaces.deleteQuietly(temp);
        }
    }

    static Remote parseRemote(String repository) {
        String input = Objects.toString(repository, "").strip();
        var scp = SCP_REMOTE.matcher(input);
        if (scp.matches() && safeSshParts(scp.group("host"), scp.group("path"))) {
            return new Remote(input, "ssh");
        }
        try {
            URI url = URI.create(input);
            if (url.getHost() != null && url.getQuery() == null && url.getFragment() == null) {
                if ("https".equalsIgnoreCase(url.getScheme()) && url.getRawUserInfo() == null
                        && input.equals(SecretRedactor.redact(input))) return new Remote(url.toASCIIString(), "https");
                if ("ssh".equalsIgnoreCase(url.getScheme()) && (url.getRawUserInfo() == null || url.getRawUserInfo().matches(SSH_USER))
                        && url.getPort() != 0 && url.getPort() <= 65535 && safeSshParts(url.getHost(), url.getRawPath())) {
                    return new Remote(url.toASCIIString(), "ssh");
                }
            }
        } catch (IllegalArgumentException ignored) {
            // Report the accepted formats without echoing user input.
        }
        throw new IllegalArgumentException("Enter an HTTPS or SSH clone URL without embedded credentials, query parameters, or fragments.");
    }

    private static boolean safeSshParts(String host, String path) {
        return host != null && !host.startsWith("-") && path != null && SSH_PATH.matcher(path).matches()
                && host.equals(SecretRedactor.redact(host)) && path.equals(SecretRedactor.redact(path));
    }

    private String fetch(Path git, Path output, Remote remote, String ref) throws IOException {
        git(git, output, "init", "--bare", "--quiet");
        runGit(git, output, remote.transport(), List.of("fetch", "--no-tags", "--depth=1", "--quiet", "--", remote.value(), ref));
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
        runGit(directory, output, null, List.of(args));
    }

    private static void runGit(Path directory, Path output, String transport, List<String> args) throws IOException {
        var command = new ArrayList<>(List.of("git", "-c", "protocol.allow=never", "-c", "core.hooksPath=/dev/null"));
        if (transport != null) command.addAll(List.of("-c", "protocol." + transport + ".allow=always"));
        command.addAll(args);
        Path error = Files.createTempFile(directory, "git-error-", ".log");
        Process git = null;
        try {
            var process = new ProcessBuilder(command).directory(directory.toFile())
                    .redirectOutput(output.toFile()).redirectError(error.toFile());
            process.environment().put("GIT_TERMINAL_PROMPT", "0");
            process.environment().put("GIT_ALLOW_PROTOCOL", Objects.toString(transport, ""));
            process.environment().put("LC_ALL", "C");
            if ("ssh".equals(transport)) {
                process.environment().put("GIT_SSH_COMMAND", "ssh -o BatchMode=yes -o StrictHostKeyChecking=yes");
                process.environment().put("GIT_SSH_VARIANT", "ssh");
            }
            git = process.start();
            if (!git.waitFor(40, TimeUnit.SECONDS)) throw new IllegalStateException("Git timed out. Check the repository connection and retry.");
            if (git.exitValue() != 0) {
                try (var stderr = Files.newInputStream(error)) {
                    throw new IllegalArgumentException(gitDiagnostic(new String(stderr.readNBytes(8192), StandardCharsets.UTF_8), git.exitValue()));
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Git skill import was interrupted");
        } finally {
            if (git != null && git.isAlive()) {
                git.descendants().forEach(ProcessHandle::destroyForcibly);
                git.destroyForcibly();
            }
            Files.deleteIfExists(error);
        }
    }

    static String gitDiagnostic(String stderr, int exitCode) {
        // Map known stderr patterns to fixed diagnostics. Remote stderr can include credentials or local paths.
        String error = stderr.toLowerCase(Locale.ROOT);
        if (error.contains("terminal prompts disabled") || error.contains("authentication failed")
                || error.contains("could not read username") || error.contains("returned error: 401")) {
            return "Git HTTPS authentication failed. Configure your Git credential helper in Terminal, or select SSH and paste the repository's SSH clone URL.";
        }
        if (error.contains("permission denied (publickey")) {
            return "SSH permission denied (publickey). Load the key for this Git host into your SSH agent and check that its public key is registered with the host.";
        }
        if (error.contains("host key verification failed") || error.contains("remote host identification has changed")) {
            return "SSH host key verification failed. Verify the host fingerprint with your Git service and establish trust in Terminal before retrying.";
        }
        if (error.contains("could not resolve")) return "Git could not resolve the repository host. Check the clone URL and your network connection.";
        if (error.contains("certificate") && error.contains("ssl")) return "Git could not verify the HTTPS certificate. Check your machine's Git trust configuration.";
        if (error.contains("couldn't find remote ref")) return "Git could not find the requested ref. Check the branch, tag, or commit.";
        if (error.contains("connection refused") || error.contains("connection timed out") || error.contains("failed to connect")) {
            return "Git could not connect to the repository. Check the hostname, port, and your network connection.";
        }
        if (error.contains("returned error: 403") || error.contains("repository not found")
                || error.contains("does not exist") || error.contains("could not read from remote repository")) {
            return "Git could not read the remote repository. Check the clone URL and your read access.";
        }
        return "Git exited with code " + exitCode + ". Check the clone URL, repository access, and ref.";
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
