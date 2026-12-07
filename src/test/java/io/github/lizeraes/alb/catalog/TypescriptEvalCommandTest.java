package io.github.lizeraes.alb.catalog;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TypescriptEvalCommandTest {

    @Test
    void typescriptTestCommandsUseAFileGlob() throws Exception {
        try (var walk = Files.walk(Path.of("tasks"), 3)) {
            for (Path taskJson : walk.filter(path -> path.getFileName().toString().equals("task.json")).toList()) {
                String text = Files.readString(taskJson);
                if (!text.contains("\"typescript\"")) {
                    continue;
                }
                assertFalse(
                        text.contains("--test test/\""),
                        () -> "Node treats test/ as a CJS module. Use a glob in " + taskJson
                );
                assertTrue(
                        text.contains("test/*.test.ts"),
                        () -> "Expected TypeScript testCommand glob in " + taskJson
                );
            }
        }
    }
}
