package io.github.lizeraes.alb.eval.perf;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentedRuntimesTest {

    @Test
    void outOfTheBoxAddsNoLanguageFlags() {
        assertTrue(DocumentedRuntimes.env("java", "out_of_the_box").isEmpty());
        assertTrue(DocumentedRuntimes.env("python", "out_of_the_box").isEmpty());
        assertTrue(DocumentedRuntimes.env("typescript", "out_of_the_box").isEmpty());
        assertEquals("python3 hidden_bench.py", DocumentedRuntimes.rewriteCommand("python", "out_of_the_box", "python3 hidden_bench.py"));
    }

    @Test
    void optimizedRuntimeIsExplicitAndPerLanguage() {
        Map<String, String> java = DocumentedRuntimes.env("java", "optimized_runtime");
        assertTrue(java.getOrDefault("JAVA_TOOL_OPTIONS", "").contains("-XX:+UseParallelGC"));
        assertTrue(java.get("JAVA_TOOL_OPTIONS").contains("-Xshare:auto"));
        Map<String, String> python = DocumentedRuntimes.env("python", "optimized_runtime");
        assertEquals("1", python.get("PYTHONOPTIMIZE"));
        Map<String, String> node = DocumentedRuntimes.env("typescript", "optimized_runtime");
        assertTrue(node.containsKey("NODE_COMPILE_CACHE"));
        assertFalse(DocumentedRuntimes.env("java", "agent_optimized").containsKey("JAVA_TOOL_OPTIONS"));
    }
}
