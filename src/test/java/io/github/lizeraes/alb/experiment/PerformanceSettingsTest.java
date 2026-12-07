package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.TaskPerformanceSpec;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceSettingsTest {

    @Test
    void blankWarmupUsesTaskDefault() {
        PerformanceSettings settings = new PerformanceSettings(
                true, List.of("out_of_the_box"), null, null, 3, 1_000_000, 5, null);
        TaskPerformanceSpec spec = TaskPerformanceSpec.defaultsFor("service-aggregator");
        assertEquals(8, settings.warmupFor(spec));
        assertEquals(40, settings.measuredFor(spec));
    }

    @Test
    void legacyCompareMapsToTwoRuntimeTracks() {
        PerformanceSettings settings = PerformanceSettings.fromNode(JsonMapper.builder().build().readTree("""
                {"enabled":true,"runtime":"compare","forks":2}
                """));
        assertEquals(List.of("out_of_the_box", "optimized_runtime"), settings.tracks());
        assertEquals(List.of(false), settings.agentPasses());
        assertEquals(List.of("out_of_the_box", "optimized_runtime"), settings.measureTracks(false));
        assertEquals(List.of("out_of_the_box"), settings.measureTracks(true));
    }

    @Test
    void agentOptimizedIsASeparatePassMeasuredOnDefaultRuntime() {
        PerformanceSettings settings = new PerformanceSettings(
                true,
                List.of("out_of_the_box", "optimized_runtime", "agent_optimized"),
                4,
                20,
                2,
                10_000,
                7,
                null
        );
        assertEquals(List.of(false, true), settings.agentPasses());
        assertTrue(settings.includes("optimized_runtime"));
        Map<String, String> env = settings.harnessEnv("out_of_the_box", TaskPerformanceSpec.defaultsFor("ledger-from-scratch"), 1, 42);
        assertEquals("4", env.get("ALB_PERF_WARMUP"));
        assertFalse(env.containsKey("JAVA_TOOL_OPTIONS"));
    }

    @Test
    void missingRequestNodeDoesNotEnableHarness() {
        assertFalse(PerformanceSettings.fromNode(null).enabled());
        assertFalse(PerformanceSettings.disabled().enabled());
    }

    @Test
    void parsesFromRequestJson() {
        JsonMapper mapper = JsonMapper.builder().build();
        PerformanceSettings settings = PerformanceSettings.fromNode(mapper.readTree("""
                {"enabled":false,"tracks":["optimized_runtime"],"warmupIterations":2,"measuredIterations":8,"forks":1,"workloadSize":10000}
                """));
        assertFalse(settings.enabled());
        assertEquals(List.of("optimized_runtime"), settings.tracks());
        assertEquals(8, settings.measuredFor(null));
        assertNull(settings.runtime());
    }
}
