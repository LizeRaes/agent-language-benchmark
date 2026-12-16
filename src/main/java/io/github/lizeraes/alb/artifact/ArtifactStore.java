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
        Path file = dir.resolve(filename).normalize();
        if (!file.startsWith(dir.normalize()) || file.equals(dir.normalize())) {
            throw new IOException("Invalid artifact path");
        }
        return file;
    }

    public String reference(Path path) {
        return properties.getDataDir().toAbsolutePath().normalize().relativize(path.toAbsolutePath().normalize())
                .toString().replace('\\', '/');
    }

    public Path storedPath(String runId, String reference) throws IOException {
        Path root = properties.artifactsDir().toAbsolutePath().normalize();
        Path run = root.resolve(runId).normalize();
        Path recorded = Path.of(reference);
        for (int i = 0; i + 2 < recorded.getNameCount(); i++) {
            if ("artifacts".equals(recorded.getName(i).toString()) && runId.equals(recorded.getName(i + 1).toString())) {
                Path path = root.resolve(recorded.subpath(i + 1, recorded.getNameCount())).normalize();
                if (run.startsWith(root) && path.startsWith(run) && path.toRealPath().startsWith(root.toRealPath())) {
                    return path;
                }
                break;
            }
        }
        throw new IOException("Artifact file is outside the run directory");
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
            Files.writeString(path, SecretRedactor.redact(Files.readString(source)), StandardCharsets.UTF_8);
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
