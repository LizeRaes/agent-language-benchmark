package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.config.AlbProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExperimentPlannerTest {

    @TempDir
    Path temp;

    @Test
    void fullMatrixUsesEachTasksSupportedLanguages() {
        ExperimentPlanner planner = planner(new AlbProperties());
        TaskCatalog catalog = new TaskCatalog(properties(), JsonMapper.builder().build());
        List<PlannedAttempt> attempts = planner.plan(request(
                List.of(),
                List.of("java", "python", "typescript"),
                List.of("cursor", "codex", "claude-code", "gemini"),
                1,
                true,
                null,
                Map.of()
        ));
        assertEquals(catalog.all().stream().mapToInt(task -> task.languages().size()).sum() * 4, attempts.size());
    }

    @Test
    void repetitionsMultiplyTheMatrix() {
        ExperimentPlanner planner = planner(new AlbProperties());
        List<PlannedAttempt> attempts = planner.plan(request(
                List.of("ledger-from-scratch"),
                List.of("java"),
                List.of("codex"),
                3,
                false,
                null,
                Map.of()
        ));
        assertEquals(3, attempts.size());
    }

    @Test
    void agentOptimizedTrackAddsASecondPass() {
        ExperimentPlanner planner = planner(new AlbProperties());
        List<PlannedAttempt> attempts = planner.plan(request(
                List.of("ledger-from-scratch"),
                List.of("java"),
                List.of("codex"),
                1,
                false,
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
                Map.of()
        ));
        assertEquals(2, attempts.size());
        assertFalse(attempts.get(0).agentOptimized());
        assertTrue(attempts.get(1).agentOptimized());
    }

    @Test
    void languageSkillsMultiplyIncludingWithout() throws Exception {
        Path skillsDir = temp.resolve("skills");
        Files.createDirectories(skillsDir.resolve("java"));
        Files.writeString(skillsDir.resolve("java").resolve("virtual-threads.md"), """
                ---
                name: Virtual threads
                ---
                Prefer virtual threads.
                """);
        AlbProperties properties = properties();
        properties.setSkillsDir(skillsDir);
        ExperimentPlanner planner = planner(properties);
        List<PlannedAttempt> attempts = planner.plan(request(
                List.of("ledger-from-scratch"),
                List.of("java"),
                List.of("codex"),
                1,
                false,
                null,
                Map.of("java", List.of("without", "virtual-threads"))
        ));
        assertEquals(2, attempts.size());
        assertNull(attempts.get(0).skillId());
        assertEquals("virtual-threads", attempts.get(1).skillId());
        assertEquals("Virtual threads", attempts.get(1).skillName());
    }

    private ExperimentPlanner planner(AlbProperties properties) {
        properties.setTasksDir(Path.of("tasks"));
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        return new ExperimentPlanner(catalog, new SkillCatalog(properties));
    }

    private AlbProperties properties() {
        AlbProperties properties = new AlbProperties();
        properties.setTasksDir(Path.of("tasks"));
        return properties;
    }

    private ExperimentRequest request(
            List<String> tasks,
            List<String> languages,
            List<String> agents,
            int repetitions,
            boolean runAll,
            PerformanceSettings performance,
            Map<String, List<String>> languageSkills
    ) {
        return new ExperimentRequest(
                tasks,
                languages,
                agents,
                List.of(""),
                List.of("baseline"),
                repetitions,
                1,
                null,
                null,
                runAll,
                null,
                performance,
                null,
                languageSkills
        );
    }
}
