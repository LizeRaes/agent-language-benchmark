package io.github.lizeraes.alb.eval;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiffServiceTest {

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
