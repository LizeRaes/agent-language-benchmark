package io.github.lizeraes.alb.eval;

import io.github.lizeraes.alb.domain.MetricValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PerformanceParserTest {

    @TempDir
    Path temp;

    @Test
    void aggregatesForkLines() throws Exception {
        Path stdout = temp.resolve("perf.log");
        Files.writeString(stdout, """
                {"p95_ms":10,"p99_ms":12,"throughput_ops":100,"peak_memory_bytes":50}
                {"p95_ms":30,"p99_ms":40,"throughput_ops":200,"peak_memory_bytes":80}
                """);
        List<MetricValue> metrics = PerformanceParser.parse(stdout, JsonMapper.builder().build());
        assertEquals(30.0, value(metrics, "runtime.p95_ms"));
        assertEquals(40.0, value(metrics, "runtime.p99_ms"));
        assertEquals(150.0, value(metrics, "runtime.throughput_ops"));
        assertEquals(80.0, value(metrics, "runtime.peak_memory_bytes"));
        assertEquals("n=2", metrics.stream().filter(m -> "runtime.p95_ms".equals(m.name())).findFirst().orElseThrow().explanation());
    }

    @Test
    void prefixesOptimizedRuntimeAndKeepsHarnessWallPrimary() throws Exception {
        Path stdout = temp.resolve("perf.log");
        Files.writeString(stdout, """
                {"track":"out_of_the_box","p95_ms":10,"wall_ms":40,"peak_rss_bytes":100}
                {"source":"harness","track":"out_of_the_box","wall_ms":50,"peak_rss_bytes":200}
                {"track":"optimized_runtime","p95_ms":8,"wall_ms":20}
                {"source":"harness","track":"optimized_runtime","wall_ms":22,"peak_rss_bytes":90}
                """);
        List<MetricValue> metrics = PerformanceParser.parse(stdout, JsonMapper.builder().build());
        assertEquals(50.0, value(metrics, "runtime.harness_wall_ms"));
        assertEquals(200.0, value(metrics, "runtime.harness_peak_rss_bytes"));
        assertEquals(10.0, value(metrics, "runtime.p95_ms"));
        assertEquals(22.0, value(metrics, "track.optimized_runtime.runtime.harness_wall_ms"));
        assertEquals(8.0, value(metrics, "track.optimized_runtime.runtime.p95_ms"));
    }

    private static double value(List<MetricValue> metrics, String name) {
        return metrics.stream()
                .filter(metric -> name.equals(metric.name()))
                .findFirst()
                .orElseThrow()
                .value();
    }
}
