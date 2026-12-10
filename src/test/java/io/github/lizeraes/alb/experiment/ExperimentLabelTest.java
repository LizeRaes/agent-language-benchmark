package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.config.AlbProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExperimentLabelTest {

    @Test
    void buildsComparableMatrixSummary() {
        AlbProperties properties = new AlbProperties();
        properties.setTasksDir(Path.of("tasks"));
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        ExperimentRequest request = new ExperimentRequest(
                List.of("unit-converter-bug-fix"),
                List.of("java", "python"),
                List.of("claude-code", "codex"),
                List.of(""),
                List.of("baseline"),
                4,
                1,
                Duration.ofMinutes(20),
                null,
                false,
                null,
                null,
                null,
                null
        );
        String summary = ExperimentLabel.summary(request, catalog);
        assertTrue(summary.contains("Java"));
        assertTrue(summary.contains("Python"));
        assertTrue(summary.contains("Claude"));
        assertTrue(summary.contains("Codex"));
        assertTrue(summary.contains("4 runs each"));
        assertEquals("Java vs Python temperature converter", ExperimentLabel.name(
                new ExperimentRequest(
                        request.taskIds(), request.languages(), request.agents(), request.models(),
                        request.toolingProfiles(), request.repetitions(), request.concurrency(),
                        request.timeout(), request.costBudgetUsd(), false, "Java vs Python temperature converter",
                        request.performance(), request.batchTimeout(), request.languageSkills()
                ),
                catalog
        ));
        assertEquals("Batch 4", ExperimentLabel.name(request, catalog, 4));
        assertEquals("Batch3-run2", ExperimentLabel.runLabel(3, 2, 12, "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"));
    }
}
