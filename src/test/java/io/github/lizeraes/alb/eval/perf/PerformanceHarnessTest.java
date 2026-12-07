package io.github.lizeraes.alb.eval.perf;

import io.github.lizeraes.alb.catalog.LanguageTaskSpec;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.catalog.TaskPerformanceSpec;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.TaskCategory;
import io.github.lizeraes.alb.eval.PerformanceParser;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.CommandRunner;
import io.github.lizeraes.alb.experiment.PerformanceSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceHarnessTest {

    @TempDir
    Path temp;

    @Test
    void recordsExternalWallAndRss() throws Exception {
        Path workspace = temp.resolve("ws");
        Files.createDirectories(workspace);
        Files.writeString(workspace.resolve("worker.py"), "print('{\"p95_ms\":12,\"throughput_ops\":9}')\n");
        Map<LanguageId, LanguageTaskSpec> languages = new EnumMap<>(LanguageId.class);
        languages.put(LanguageId.PYTHON, new LanguageTaskSpec(
                null,
                null,
                "true",
                "python3 worker.py",
                List.of(),
                List.of(),
                List.of(),
                Map.of()
        ));
        TaskDefinition task = new TaskDefinition(
                "toy",
                "toy",
                "1.0.0",
                TaskCategory.FROM_SCRATCH,
                "Toy",
                "",
                "1",
                workspace,
                "",
                "",
                languages,
                new TaskPerformanceSpec("generic", 0, 1, 1)
        );
        PerformanceHarness harness = new PerformanceHarness(new CommandRunner());
        Path out = temp.resolve("out.log");
        Path err = temp.resolve("err.log");
        harness.measure(
                task,
                LanguageId.PYTHON,
                workspace,
                out,
                err,
                Duration.ofSeconds(20),
                new CancellationToken(),
                new PerformanceSettings(true, List.of("out_of_the_box"), 0, 1, 1, 100, 5, null),
                task.performance(),
                "out_of_the_box",
                1,
                1
        );
        String log = Files.readString(out);
        assertTrue(log.contains("\"source\":\"harness\""));
        assertTrue(log.contains("\"track\":\"out_of_the_box\""));
        var metrics = PerformanceParser.parse(out, JsonMapper.builder().build());
        assertEquals(12.0, metrics.stream().filter(m -> "runtime.p95_ms".equals(m.name())).findFirst().orElseThrow().value());
        assertTrue(metrics.stream().anyMatch(m -> "runtime.harness_wall_ms".equals(m.name()) && m.value() >= 0));
    }
}
