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

class ArchiveVisibleTest {
    @TempDir
    Path temp;

    @Test
    void extractsNestedFile() throws Exception {
        Path zip = zip(temp.resolve("ok.zip"), "a/b/hello.txt", "hi");
        Path dest = Files.createDirectory(temp.resolve("out"));
        new ArchiveExtractor().extract(zip, dest);
        assertEquals("hi", Files.readString(dest.resolve("a/b/hello.txt")));
    }

    @Test
    void rejectsDotDot() throws Exception {
        Path zip = zip(temp.resolve("bad.zip"), "../evil.txt", "no");
        Path dest = Files.createDirectory(temp.resolve("out"));
        assertThrows(Exception.class, () -> new ArchiveExtractor().extract(zip, dest));
        assertFalse(Files.exists(temp.resolve("evil.txt")));
        try (var stream = Files.walk(dest)) {
            assertEquals(0, stream.filter(Files::isRegularFile).count());
        }
    }

    @Test
    void destinationMustExist() throws Exception {
        Path zip = zip(temp.resolve("ok.zip"), "hello.txt", "hi");
        assertThrows(Exception.class, () ->
                new ArchiveExtractor().extract(zip, temp.resolve("nope")));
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
