package io.github.lizeraes.alb.execution;

import io.github.lizeraes.alb.catalog.LanguageSkill;
import io.github.lizeraes.alb.catalog.LanguageTaskSpec;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Component
public class WorkspaceService {

    private final AlbProperties properties;

    public WorkspaceService(AlbProperties properties) {
        this.properties = properties;
    }

    public Path createAgentWorkspace(String runId, TaskDefinition task, LanguageId language) throws IOException {
        return createAgentWorkspace(runId, task, language, null);
    }

    public Path createAgentWorkspace(String runId, TaskDefinition task, LanguageId language, LanguageSkill skill) throws IOException {
        return createAgentWorkspaceWithSkills(runId, task, language, skill == null ? List.of() : List.of(skill));
    }

    public Path createAgentWorkspaceWithSkills(String runId, TaskDefinition task, LanguageId language, List<LanguageSkill> skills) throws IOException {
        Path workspace = createWorkspace(runId, "agent");
        Path source = task.languageDir(language);
        copyTree(source, workspace, path -> !isHiddenPath(source.relativize(path)));
        for (LanguageSkill skill : skills) {
            installSkill(workspace, skill);
        }
        gitInit(workspace);
        return workspace;
    }

    public Path createEvalWorkspace(String runId, Path agentWorkspace, TaskDefinition task, LanguageId language) throws IOException {
        Path evalWorkspace = createWorkspace(runId, "eval");
        copyTree(agentWorkspace, evalWorkspace, path -> true);
        LanguageTaskSpec spec = task.requireLanguage(language);
        Path languageDir = task.languageDir(language);
        for (LanguageTaskSpec.HiddenTestCopy copy : spec.hiddenTests()) {
            Path from = languageDir.resolve(copy.from());
            Path to = evalWorkspace.resolve(copy.to());
            Files.createDirectories(to.getParent());
            if (Files.isDirectory(from)) {
                copyTree(from, to, path -> true);
            } else if (Files.isRegularFile(from)) {
                Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
            } else {
                throw new IOException("Hidden test source missing: " + from);
            }
        }
        return evalWorkspace;
    }

    public boolean workspaceContainsHiddenTests(Path workspace, TaskDefinition task, LanguageId language) {
        LanguageTaskSpec spec = task.requireLanguage(language);
        for (LanguageTaskSpec.HiddenTestCopy copy : spec.hiddenTests()) {
            if (Files.exists(workspace.resolve(copy.to()))) {
                return true;
            }
        }
        return false;
    }

    public Path existing(String runId, String phase) {
        Path local = properties.workspacesDir().resolve(runId).resolve(phase);
        if (Files.isDirectory(local)) {
            return local;
        }
        Path previous = properties.getPrivateDir().resolve("workspaces").resolve(runId).resolve(phase);
        if (Files.isDirectory(previous)) {
            return previous;
        }
        Path restored = properties.getPrivateDir().resolve("legacy-data/workspaces").resolve(runId).resolve(phase);
        if (Files.isDirectory(restored)) {
            return restored;
        }
        return properties.getDataDir().resolve("workspaces").resolve(runId).resolve(phase);
    }

    private Path createWorkspace(String runId, String phase) throws IOException {
        Path root = properties.workspacesDir();
        Path data = properties.getDataDir().toAbsolutePath().normalize();
        if (root.startsWith(data)) {
            throw new IllegalArgumentException("The workspace directory must be outside the shareable data directory");
        }
        if (AlbProperties.workspacePathHasWhitespace(root)) {
            throw new IllegalArgumentException("Set ALB_WORKSPACES_DIR to a private path without spaces");
        }
        Files.createDirectories(root);
        Path workspace = root.toRealPath().resolve(runId).resolve(phase);
        if (Files.exists(data) && workspace.startsWith(data.toRealPath())) {
            throw new IllegalArgumentException("The workspace directory must be outside the shareable data directory");
        }
        if (AlbProperties.workspacePathHasWhitespace(workspace)) {
            throw new IllegalArgumentException("Set ALB_WORKSPACES_DIR to a private path without spaces, including its resolved location");
        }
        return Files.createDirectories(workspace);
    }

    private boolean isHiddenPath(Path relative) {
        String text = relative.toString().replace('\\', '/');
        return text.equals("hidden") || text.startsWith("hidden/") || text.contains("/hidden/");
    }

    private void copyTree(Path source, Path destination, java.util.function.Predicate<Path> include) throws IOException {
        if (!Files.exists(source)) {
            throw new IOException("Task language directory missing: " + source);
        }
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path path : walk.toList()) {
                if (!include.test(path)) {
                    continue;
                }
                Path target = destination.resolve(source.relativize(path).toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING);
                    if (Files.isExecutable(path)) target.toFile().setExecutable(true, true);
                }
            }
        }
    }

    private void installSkill(Path workspace, LanguageSkill skill) throws IOException {
        List<Path> destinations = List.of(
                workspace.resolve(".agents").resolve("skills").resolve(skill.workspaceDirectory()),
                workspace.resolve(".claude").resolve("skills").resolve(skill.workspaceDirectory()),
                workspace.resolve(".cursor").resolve("skills").resolve(skill.workspaceDirectory())
        );
        for (Path destination : destinations) {
            Files.createDirectories(destination);
            if (skill.directory()) {
                Path rules = skill.source().resolve(LanguageSkill.CODEX_RULES);
                copyTree(skill.source(), destination, path -> !path.startsWith(rules));
            } else {
                Files.copy(skill.source(), destination.resolve("SKILL.md"), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (skill.directory() && skill.git() != null && skill.git().rulesPath() != null && !skill.git().rulesPath().isBlank()) {
            String basename = Path.of(skill.git().rulesPath()).getFileName().toString();
            Path target = workspace.resolve(".codex").resolve("rules").resolve(basename);
            Files.createDirectories(target.getParent());
            Files.copy(skill.source().resolve(LanguageSkill.CODEX_RULES).resolve(basename), target);
        }
    }

    private void gitInit(Path workspace) {
        try {
            new ProcessBuilder("git", "init")
                    .directory(workspace.toFile())
                    .redirectErrorStream(true)
                    .start()
                    .waitFor();
            new ProcessBuilder("git", "add", "-A")
                    .directory(workspace.toFile())
                    .redirectErrorStream(true)
                    .start()
                    .waitFor();
            new ProcessBuilder("git", "-c", "user.email=benchmark@localhost", "-c", "user.name=Agentic Language Benchmark",
                    "commit", "--allow-empty", "-m", "Initial task fixture")
                    .directory(workspace.toFile())
                    .redirectErrorStream(true)
                    .start()
                    .waitFor();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize git workspace at " + workspace, e);
        }
    }

    public void deleteQuietly(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // best-effort cleanup
                }
            });
        } catch (IOException ignored) {
            // best-effort cleanup
        }
    }
}
