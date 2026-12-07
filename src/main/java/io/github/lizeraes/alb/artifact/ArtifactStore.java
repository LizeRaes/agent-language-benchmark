package io.github.lizeraes.alb.artifact;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.security.SecretRedactor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

@Component
public class ArtifactStore {

    private final AlbProperties properties;

    public ArtifactStore(AlbProperties properties) {
        this.properties = properties;
    }

    public Path runDir(String runId) {
        return properties.artifactsDir().resolve(runId);
    }

    public Path resolve(String runId, String filename) throws IOException {
        Path dir = runDir(runId);
        Files.createDirectories(dir);
        return dir.resolve(filename);
    }

    public StoredArtifact writeText(String runId, String filename, String content) throws IOException {
        String redacted = SecretRedactor.redact(content == null ? "" : content);
        Path path = resolve(runId, filename);
        Files.writeString(path, redacted, StandardCharsets.UTF_8);
        return new StoredArtifact(path, "text/plain", Files.size(path), sha256(path));
    }

    public StoredArtifact copy(String runId, String filename, Path source) throws IOException {
        Path path = resolve(runId, filename);
        if (Files.exists(source)) {
            Files.copy(source, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } else {
            Files.writeString(path, "");
        }
        return new StoredArtifact(path, probeType(filename), Files.size(path), sha256(path));
    }

    public String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(Files.readAllBytes(path));
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception e) {
            throw new IOException("Unable to hash " + path, e);
        }
    }

    private String probeType(String filename) {
        if (filename.endsWith(".json") || filename.endsWith(".jsonl")) {
            return "application/json";
        }
        if (filename.endsWith(".xml")) {
            return "application/xml";
        }
        if (filename.endsWith(".diff") || filename.endsWith(".patch")) {
            return "text/x-diff";
        }
        return "text/plain";
    }

    public record StoredArtifact(Path path, String mediaType, long bytes, String sha256) {
    }
}
