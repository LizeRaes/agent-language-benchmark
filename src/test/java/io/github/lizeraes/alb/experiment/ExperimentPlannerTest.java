package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.McpServers;
import io.github.lizeraes.alb.catalog.ToolingSettings;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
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

    @Test
    void fullFactorialCrossesSkillAndServerSubsetsIncludingBothBaselines() throws Exception {
        AlbProperties properties = properties();
        properties.setDataDir(temp.resolve("data"));
        properties.setPrivateDir(temp.resolve("private"));
        properties.setSkillsDir(temp.resolve("skills"));
        Path java = Files.createDirectories(temp.resolve("skills/java"));
        Files.writeString(java.resolve("style-a.md"), "# Style A\n");
        Files.writeString(java.resolve("style-b.md"), "# Style B\n");
        var json = JsonMapper.builder().build();
        var tooling = new ToolingSettings(properties, json);
        tooling.save(LanguageId.JAVA, new ToolingSettings.Language(List.of(), List.of(
                new ToolingSettings.Server("server-a", "http", null, null, "http://127.0.0.1:8123/mcp", null, List.of(), null, null, null, null),
                new ToolingSettings.Server("server-b", "http", null, null, "http://127.0.0.1:8124/mcp", null, List.of(), null, null, null, null)
        ), List.of()));
        var planner = new ExperimentPlanner(new TaskCatalog(properties, json), new SkillCatalog(properties), null,
                new McpServers(properties, tooling, json, 8085));
        var request = new ExperimentRequest(List.of("ledger-from-scratch"), List.of("java"), List.of("codex"),
                List.of(""), List.of("baseline"), 1, 1, null, null, false, null, null, null,
                Map.of("java", List.of("style-b", "style-a")), Map.of(), List.of(), null, null, false,
                Map.of("java", List.of("server-b", "server-a")), true, true);
        var plan = planner.design(request);
        assertEquals(16, plan.combinations());
        assertEquals(16, plan.attempts().size());
        assertTrue(plan.attempts().stream().anyMatch(attempt -> attempt.skillId() == null && attempt.mcpServers().isEmpty()));
        var both = plan.attempts().stream().filter(attempt -> "style-a+style-b".equals(attempt.skillId())
                && "server-a + server-b".equals(attempt.mcpName())).findFirst().orElseThrow();
        assertEquals(2, both.withAttemptNumber(2).mcpServers().size());
        assertEquals("style-a+style-b", both.withAttemptNumber(2).skillId());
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
