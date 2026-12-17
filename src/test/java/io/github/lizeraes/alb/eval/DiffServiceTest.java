package io.github.lizeraes.alb.eval;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiffServiceTest {

    @Test
    void reconstructsSourceCountsWithoutCountingTheMavenCache(@TempDir Path dir) throws IOException {
        Path patch = Files.writeString(dir.resolve("solution.diff"), """
                diff --git a/src/Foo.java b/src/Foo.java
                --- a/src/Foo.java
                +++ b/src/Foo.java
                @@ -1,2 +1,3 @@
                 class Foo {
                -}
                +  int value;
                +}
                diff --git a/.maven-cache/dependency.pom b/.maven-cache/dependency.pom
                --- /dev/null
                +++ b/.maven-cache/dependency.pom
                @@ -0,0 +1,3000 @@
                +This truncated cache diff must never affect source counts.
                """);
        assertEquals(new DiffService.PatchCounts(2, 1, 1), DiffService.historicalCounts(patch).orElseThrow());
        assertFalse(DiffService.dropNoise(Files.readString(patch)).contains(".maven-cache"));
    }

    @Test
    void dropsBuildOutputAndKeepsSource() {
        String diff = """
                diff --git a/src/main/java/io/alb/convert/TemperatureConverter.java b/src/main/java/io/alb/convert/TemperatureConverter.java
                --- a/src/main/java/io/alb/convert/TemperatureConverter.java
                +++ b/src/main/java/io/alb/convert/TemperatureConverter.java
                @@ -1 +1 @@
                -return celsius * 2 + 32;
                +return celsius * 9.0 / 5.0 + 32.0;
                diff --git a/target/classes/io/alb/convert/TemperatureConverter.class b/target/classes/io/alb/convert/TemperatureConverter.class
                --- /dev/null
                +++ b/target/classes/io/alb/convert/TemperatureConverter.class
                Binary files /dev/null and b/target/classes/io/alb/convert/TemperatureConverter.class differ
                """;
        String kept = DiffService.dropNoise(diff);
        assertTrue(kept.contains("TemperatureConverter.java"));
        assertFalse(kept.contains("target/classes"));
        assertTrue(DiffService.noisePath("target/classes/Foo.class"));
        assertFalse(DiffService.noisePath("src/main/java/Foo.java"));
    }
}
