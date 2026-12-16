package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.security.SecretRedactor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class RunInputFingerprint {

    private RunInputFingerprint() {}

    static String of(Path root) {
        MessageDigest digest = digest();
        try (var files = Files.walk(root)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                if (Files.isSymbolicLink(file)) {
                    throw new IOException("Symbolic links are unsupported in versioned run inputs");
                }
                String name = root.relativize(file).toString().replace('\\', '/');
                update(digest, SecretRedactor.redact(name));
                // Hash sanitized text so fingerprints cannot disclose a low-entropy credential.
                update(digest, SecretRedactor.redact(Files.readString(file)));
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Unable to fingerprint task or skill inputs", e);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static String text(String value) {
        MessageDigest digest = digest();
        update(digest, value);
        return HexFormat.of().formatHex(digest.digest());
    }

    static void verify(String expected, Path path) {
        if (!expected.isBlank() && !expected.equals(of(path))) {
            throw new IllegalStateException("Task or skill inputs changed after this run was planned");
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(java.nio.ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
