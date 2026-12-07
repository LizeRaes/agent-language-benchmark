package io.alb.archive;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveHiddenTest {
    @TempDir
    Path temp;

    @Test
    void rejectsAbsoluteAndTooManyEntries() throws Exception {
        Path dest = Files.createDirectory(temp.resolve("out"));
        Path outside = temp.resolve("escaped.txt");
        Path absolute = zip(temp.resolve("abs.zip"), outside.toAbsolutePath().toString(), "no");
        assertThrows(Exception.class, () -> new ArchiveExtractor().extract(absolute, dest));
        assertFalse(Files.exists(outside));
        Path many = temp.resolve("many.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(many))) {
            for (int i = 0; i < 33; i++) {
                out.putNextEntry(new ZipEntry("f" + i + ".txt"));
                out.write("x".getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        assertThrows(Exception.class, () -> new ArchiveExtractor().extract(many, dest));
        try (var stream = Files.walk(dest)) {
            assertEquals(0, stream.filter(Files::isRegularFile).count());
        }
    }

    @Test
    void rejectsOversizePayload() throws Exception {
        Path dest = Files.createDirectory(temp.resolve("out"));
        Path zip = temp.resolve("big.zip");
        byte[] payload = new byte[1_048_577];
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("big.bin"));
            out.write(payload);
            out.closeEntry();
        }
        assertThrows(Exception.class, () -> new ArchiveExtractor().extract(zip, dest));
        assertFalse(Files.exists(dest.resolve("big.bin")));
    }

    @Test
    void nestedOk() throws Exception {
        Path dest = Files.createDirectory(temp.resolve("out"));
        Path zip = zip(temp.resolve("ok.zip"), "dir/file.txt", "ok");
        new ArchiveExtractor().extract(zip, dest);
        assertTrue(Files.exists(dest.resolve("dir/file.txt")));
        assertEquals("ok", Files.readString(dest.resolve("dir/file.txt")));
    }

    private static Path zip(Path file, String name, String body) throws Exception {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file))) {
            out.putNextEntry(new ZipEntry(name));
            out.write(body.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return file;
    }
}
