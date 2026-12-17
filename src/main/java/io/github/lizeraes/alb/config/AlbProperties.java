package io.github.lizeraes.alb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

@ConfigurationProperties(prefix = "alb")
public class AlbProperties {

    private String version = "0.1.0";
    private Path dataDir = Path.of("data");
    private Path privateDir;
    private Path workspacesDir;
    private Path tasksDir = Path.of("tasks");
    private Path skillsDir = Path.of("skills");
    private Path mcpDir = Path.of("mcp");
    private Path frontendDir = Path.of("frontend/dist");
    private Duration defaultTimeout = Duration.ofMinutes(2);
    private int defaultConcurrency = 1;
    private int backupRetentionDays = 14;
    private String attribution = "Agentic Language Benchmark · github.com/lizeraes/agent-language-benchmark";

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public Path getDataDir() {
        return dataDir;
    }

    public void setDataDir(Path dataDir) {
        this.dataDir = dataDir;
    }

    public Path getPrivateDir() {
        Path directory = privateDir == null ? dataDir.resolveSibling(dataDir.getFileName() + "-private") : privateDir;
        if (directory.toAbsolutePath().normalize().startsWith(dataDir.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("The private runtime directory must be outside the shareable data directory");
        }
        return directory;
    }

    public void setPrivateDir(Path privateDir) {
        this.privateDir = privateDir;
    }

    public Path getTasksDir() {
        return tasksDir;
    }

    public void setTasksDir(Path tasksDir) {
        this.tasksDir = tasksDir;
    }

    public Path getSkillsDir() {
        return skillsDir;
    }

    public void setSkillsDir(Path skillsDir) {
        this.skillsDir = skillsDir;
    }

    public Path getMcpDir() {
        return mcpDir;
    }

    public void setMcpDir(Path mcpDir) {
        this.mcpDir = mcpDir;
    }

    public Path getFrontendDir() {
        return frontendDir;
    }

    public void setFrontendDir(Path frontendDir) {
        this.frontendDir = frontendDir;
    }

    public Duration getDefaultTimeout() {
        return defaultTimeout;
    }

    public void setDefaultTimeout(Duration defaultTimeout) {
        this.defaultTimeout = defaultTimeout;
    }

    public int getDefaultConcurrency() {
        return defaultConcurrency;
    }

    public void setDefaultConcurrency(int defaultConcurrency) {
        this.defaultConcurrency = defaultConcurrency;
    }

    public String getAttribution() {
        return attribution;
    }

    public void setAttribution(String attribution) {
        this.attribution = attribution;
    }

    public int getBackupRetentionDays() {
        return backupRetentionDays;
    }

    public void setBackupRetentionDays(int backupRetentionDays) {
        this.backupRetentionDays = Math.max(1, backupRetentionDays);
    }

    public Path databaseFile() {
        return dataDir.resolve("alb.sqlite");
    }

    public Path backupsDir() {
        return dataDir.resolve("backups");
    }

    public Path artifactsDir() {
        return dataDir.resolve("artifacts");
    }

    public Path workspacesDir() {
        Path legacy = getPrivateDir().resolve("workspaces").toAbsolutePath().normalize();
        if (workspacesDir != null) {
            return workspacesDir.toAbsolutePath().normalize();
        }
        if (!workspacePathHasWhitespace(legacy)) {
            return legacy;
        }
        String namespace = UUID.nameUUIDFromBytes(legacy.toString().getBytes(StandardCharsets.UTF_8)).toString();
        return Path.of(System.getProperty("user.home"), ".agent-language-benchmark", "workspaces", namespace);
    }

    public void setWorkspacesDir(Path workspacesDir) {
        this.workspacesDir = workspacesDir == null || workspacesDir.toString().isBlank() ? null : workspacesDir;
    }

    public static boolean workspacePathHasWhitespace(Path path) {
        return path.toString().codePoints().anyMatch(code -> Character.isWhitespace(code) || Character.isSpaceChar(code));
    }
}
