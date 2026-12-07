package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.config.AlbProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExperimentPlannerTest {

    @Test
    void fullPrototypeMatrixIsThirtySix() {
        AlbProperties properties = new AlbProperties();
        properties.setTasksDir(Path.of("tasks"));
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        ExperimentPlanner planner = new ExperimentPlanner(catalog);
        List<PlannedAttempt> attempts = planner.plan(new ExperimentRequest(
                List.of(),
                List.of("java", "python", "typescript"),
                List.of("cursor", "codex", "claude-code", "gemini"),
                List.of(""),
                List.of("baseline"),
                1,
                1,
                null,
                null,
                true,
                null,
                null,
                null
        ));
        assertEquals(catalog.all().size() * 3 * 4, attempts.size());
    }

    @Test
    void repetitionsMultiplyTheMatrix() {
        AlbProperties properties = new AlbProperties();
        properties.setTasksDir(Path.of("tasks"));
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        ExperimentPlanner planner = new ExperimentPlanner(catalog);
        List<PlannedAttempt> attempts = planner.plan(new ExperimentRequest(
                List.of("ledger-from-scratch"),
                List.of("java"),
                List.of("codex"),
                List.of(""),
                List.of("baseline"),
                3,
                1,
                null,
                null,
                false,
                null,
                null,
                null
        ));
        assertEquals(3, attempts.size());
    }

    @Test
    void agentOptimizedTrackAddsASecondPass() {
        AlbProperties properties = new AlbProperties();
        properties.setTasksDir(Path.of("tasks"));
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        ExperimentPlanner planner = new ExperimentPlanner(catalog);
        List<PlannedAttempt> attempts = planner.plan(new ExperimentRequest(
                List.of("ledger-from-scratch"),
                List.of("java"),
                List.of("codex"),
                List.of(""),
                List.of("baseline"),
                1,
                1,
                null,
                null,
                false,
                null,
                new PerformanceSettings(
                        true,
                        List.of("out_of_the_box", "agent_optimized"),
                        null,
                        null,
                        3,
                        1_000_000,
                        5,
                        null
                ),
                null
        ));
        assertEquals(2, attempts.size());
        assertFalse(attempts.get(0).agentOptimized());
        assertTrue(attempts.get(1).agentOptimized());
    }
}
