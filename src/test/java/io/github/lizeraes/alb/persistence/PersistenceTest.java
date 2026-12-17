package io.github.lizeraes.alb.persistence;

import io.github.lizeraes.alb.domain.RunStatus;
import io.github.lizeraes.alb.experiment.ExperimentService;
import io.github.lizeraes.alb.experiment.ExperimentRequest;
import io.github.lizeraes.alb.experiment.RunOrchestrator;
import io.github.lizeraes.alb.experiment.PlannedAttempt;
import io.github.lizeraes.alb.experiment.PerformanceSettings;
import io.github.lizeraes.alb.artifact.ArtifactStore;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.catalog.TaskPerformanceSpec;
import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.McpServers;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.eval.perf.PerformanceHarness;
import io.github.lizeraes.alb.eval.perf.PerformanceMeasureService;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.CommandResult;
import io.github.lizeraes.alb.execution.WorkspaceService;
import io.github.lizeraes.alb.experiment.LiveProgressService;
import io.github.lizeraes.alb.agent.AgentSettingsStore;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.ToolingProfile;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class PersistenceTest {

    static final Path TEMP;

    static {
        try {
            TEMP = Files.createTempDirectory("alb-persist");
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("alb.data-dir", () -> TEMP.toString());
        registry.add("alb.tasks-dir", () -> "tasks");
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + TEMP.resolve("alb.sqlite"));
    }

    @Autowired
    JdbcClient jdbc;

    @Autowired
    RunRepository repository;

    @Autowired
    ExperimentService experiments;

    @Autowired
    DatabaseBackupService backups;

    @Autowired
    RunOrchestrator orchestrator;

    @Autowired
    AgentSettingsStore settings;

    @Autowired
    JsonMapper mapper;

    @Autowired TaskCatalog taskCatalog;
    @Autowired WorkspaceService workspaces;
    @Autowired ArtifactStore artifacts;
    @Autowired LiveProgressService live;
    @Autowired AlbProperties properties;
    @Autowired SkillCatalog skillCatalog;

    @Test
    void queuesAndInstallsBothMembersOfACombinedIntervention() throws Exception {
        Path skills = Files.createDirectories(properties.getPrivateDir().resolve("skills/java"));
        Files.writeString(skills.resolve("compound-a.md"), "# Compound A");
        Files.writeString(skills.resolve("compound-b.md"), "# Compound B");
        String batch = UUID.randomUUID().toString();
        repository.insertExperiment(batch, "Combined interventions", "", null, "{}", 1, 1, repository.nextBatchNumber());
        var servers = List.of(
                new McpServers.Binding("server-a", "http://127.0.0.1:8123/mcp", null, null, List.of(), null),
                new McpServers.Binding("server-b", "http://127.0.0.1:8124/mcp", null, null, List.of(), null));
        var attempt = new PlannedAttempt("ledger-from-scratch", LanguageId.JAVA, AgentId.CODEX, "",
                ToolingProfile.BASELINE, 1, false, "compound-a+compound-b", "Compound A + Compound B", servers);
        String id = orchestrator.createQueuedRun(batch, attempt, Duration.ofMinutes(2), Map.of(), Map.of());
        var run = repository.findRun(id).orElseThrow();
        var config = mapper.readTree(String.valueOf(run.get("config_json")));
        assertEquals(2, config.path("mcpBindings").size());
        assertEquals(2, config.path("skillComponents").size());
        String prompt = (String) run.get("prompt_text");
        assertTrue(prompt.contains("$compound-a") && prompt.contains("$compound-b"));
        assertTrue(prompt.contains("alb_server-a") && prompt.contains("alb_server-b"));
        var selected = List.of(skillCatalog.require(LanguageId.JAVA, "compound-a"), skillCatalog.require(LanguageId.JAVA, "compound-b"));
        var workspace = workspaces.createAgentWorkspaceWithSkills(id, taskCatalog.require(attempt.taskId()), attempt.language(), selected);
        for (var skill : selected) {
            assertTrue(Files.isRegularFile(workspace.resolve(".agents/skills").resolve(skill.workspaceDirectory()).resolve("SKILL.md")));
        }
    }

    @Test
    void fillsOnlyMissingMeasurementsAndPoolsRuntimeSettingsPerRun() throws Exception {
        String batch = UUID.randomUUID().toString();
        repository.insertExperiment(batch, "Performance coverage", "", null, "{}", 2, 1, repository.nextBatchNumber());
        var plan = new PlannedAttempt("transaction-pipeline", LanguageId.JAVA, AgentId.CODEX, "",
                ToolingProfile.BASELINE, 1, false);
        String first = orchestrator.createQueuedRun(batch, plan, Duration.ofMinutes(2), Map.of(), Map.of());
        String second = orchestrator.createQueuedRun(batch, plan, Duration.ofMinutes(2), Map.of(), Map.of());
        List<String> ids = List.of(first, second);
        for (String id : ids) {
            repository.updateRun(id, Map.of("status", "succeeded", "success", 1));
            Files.createDirectories(workspaces.existing(id, "eval"));
        }
        var harness = new PerformanceHarness(null) {
            @Override
            public CommandResult measure(TaskDefinition task, LanguageId language, Path workspace, Path stdout, Path stderr,
                                         Duration timeout, CancellationToken cancellation, PerformanceSettings settings,
                                         TaskPerformanceSpec spec, String track, int fork, long seed) throws java.io.IOException {
                int value = settings.workloadSize() == 1_000_000L ? 10 : "optimized_runtime".equals(track) ? 50 : 30;
                Files.writeString(stdout, mapper.writeValueAsString(Map.of("track", track, "p95_ms", value)) + "\n");
                return new CommandResult(settings.workloadSize() == 10_000 ? 1 : 0, Duration.ZERO, false, false);
            }
        };
        var performance = new PerformanceMeasureService(repository, taskCatalog, workspaces, artifacts, harness, live, properties, mapper);
        assertEquals(0, awaitPerformance(performance, performance.start(List.of(first), PerformanceSettings.defaults(), 1)).get("failed"));
        var custom = new PerformanceSettings(true, List.of("out_of_the_box", "optimized_runtime"),
                null, null, 1, 100_000, 5, null);
        var fill = performance.start(ids, custom, 3);
        assertEquals(5, fill.get("total"));
        assertEquals(0, awaitPerformance(performance, fill).get("failed"));
        var failing = new PerformanceSettings(true, List.of("out_of_the_box"), null, null, 1, 10_000, 5, null);
        assertEquals(1, awaitPerformance(performance, performance.start(List.of(first), failing, 4)).get("failed"));
        var results = (List<?>) performance.snapshot(ids).get("runs");
        assertEquals(1, ((Map<?, ?>) results.get(0)).get("defaultMeasurements"));
        assertEquals(2, ((Map<?, ?>) results.get(0)).get("customMeasurements"));
        assertEquals(3, ((Map<?, ?>) results.get(1)).get("customMeasurements"));
        assertEquals(1L, ((Map<?, ?>) results.get(0)).get("unsuccessfulMeasurements"));
        assertEquals(0, performance.start(ids, custom, 3).get("total"));
        String comparison = UUID.randomUUID().toString();
        repository.insertComparison(comparison, null, "Performance", null, "", "{}");
        repository.addRunsToComparison(comparison, ids);
        var runtime = repository.comparisonMetrics(comparison).stream()
                .filter(row -> "runtime.p95_ms".equals(row.get("name"))).toList();
        assertEquals(2, runtime.size());
        assertEquals(30.0, runtime.stream().filter(row -> first.equals(row.get("run_id"))).findFirst().orElseThrow().get("value"));
        assertEquals(40.0, runtime.stream().filter(row -> second.equals(row.get("run_id"))).findFirst().orElseThrow().get("value"));
    }

    private Map<String, Object> awaitPerformance(PerformanceMeasureService performance, Map<String, Object> started) throws InterruptedException {
        String id = String.valueOf(started.get("id"));
        for (int attempt = 0; attempt < 300; attempt++) {
            var job = performance.job(id);
            if (!"running".equals(job.get("status"))) {
                return job;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Performance measurements did not finish");
    }

    @Test
    void cancellingAPausedBatchCancelsOnlyItsPendingRunsAndKeepsFinishedResults() {
        String batch = UUID.randomUUID().toString();
        String other = UUID.randomUUID().toString();
        repository.insertExperiment(batch, "To cancel", "", null, "{}", 3, 1, repository.nextBatchNumber());
        repository.insertExperiment(other, "Other batch", "", null, "{}", 1, 1, repository.nextBatchNumber());
        repository.updateExperimentStatus(batch, "paused", null);
        repository.updateExperimentStatus(other, "paused", null);

        var plan = new PlannedAttempt("ledger-from-scratch", LanguageId.JAVA, AgentId.CODEX, "",
                ToolingProfile.BASELINE, 1, false);
        String finished = orchestrator.createQueuedRun(batch, plan, Duration.ofMinutes(2), Map.of(), Map.of());
        String queued = orchestrator.createQueuedRun(batch, plan, Duration.ofMinutes(2), Map.of(), Map.of());
        String paused = orchestrator.createQueuedRun(batch, plan, Duration.ofMinutes(2), Map.of(), Map.of());
        String untouched = orchestrator.createQueuedRun(other, plan, Duration.ofMinutes(2), Map.of(), Map.of());
        repository.updateRun(finished, Map.of("status", "succeeded", "tests_passed", 8));
        repository.updateRun(paused, Map.of("status", "paused"));
        var result = repository.findRun(finished).orElseThrow();

        assertEquals(2, experiments.stop(batch).get("cancelledPendingRuns"));
        assertEquals(result, repository.findRun(finished).orElseThrow());
        assertEquals("cancelled", repository.findRun(queued).orElseThrow().get("status"));
        assertEquals("never_started", repository.findRun(queued).orElseThrow().get("failure_category"));
        assertEquals("cancelled", repository.findRun(paused).orElseThrow().get("status"));
        assertEquals("queued", repository.findRun(untouched).orElseThrow().get("status"));
        assertFalse(repository.prepareQueuedRun(queued));
        assertEquals(0, experiments.stop(batch).get("cancelledPendingRuns"));
        assertEquals("cancelled", experiments.resume(batch).get("status"));
        experiments.stop(other);
    }

    @Test
    void oneFinishedRunCanBeCarriedIntoMultipleExperimentsWithoutExecution() {
        String sourceBatch = UUID.randomUUID().toString();
        String runId = UUID.randomUUID().toString();
        repository.insertExperiment(sourceBatch, "Source", "", null, "{}", 1, 1, repository.nextBatchNumber());
        jdbc.sql("""
                INSERT INTO runs(id, experiment_id, task_id, category, language, agent, tooling_profile, attempt_number,
                                 status, created_at, config_json)
                VALUES (:id, :source, 'ledger-from-scratch', 'from_scratch', 'java', 'codex', 'baseline', 1,
                        'succeeded', :created, '{}')
                """).param("id", runId).param("source", sourceBatch).param("created", Instant.now().toString()).update();

        ExperimentRequest request = new ExperimentRequest(List.of(), List.of(), List.of(), List.of(),
                List.of(), 1, 1, null, null, false, "Reuse evidence", null, null,
                Map.of(), Map.of(), List.of(runId, runId), "What changes?", null, true);
        assertEquals(0, experiments.preview(request).get("plannedAttempts"));
        assertEquals(1, experiments.preview(request).get("reusedRuns"));
        String firstBatch = experiments.start(request);
        String secondBatch = experiments.start(request);
        assertEquals(1, repository.reusedRuns(firstBatch).size());
        assertEquals(1, repository.reusedRuns(secondBatch).size());
        assertTrue(repository.queuedRuns(firstBatch).isEmpty());
        assertEquals(sourceBatch, repository.findRun(runId).orElseThrow().get("experiment_id"));
        assertEquals("succeeded", experiments.get(firstBatch).get("status"));
        var comparison = experiments.createGroup("Both selections", null, List.of(), List.of(firstBatch, secondBatch));
        assertEquals(1, repository.countComparisonRuns(String.valueOf(comparison.get("id"))));
    }

    @Test
    void queuedConfigurationKeepsAgentSettingsAfterTheGlobalSettingsChange() {
        String batch = UUID.randomUUID().toString();
        repository.insertExperiment(batch, "Snapshot", "", null, "{}", 1, 1, repository.nextBatchNumber());
        Map<String, String> original = settings.get("codex");
        try {
            settings.put("codex", Map.of("model", "gpt-5.1-codex", "search", "false", "sandbox", "read-only"));
            Map<String, String> snapshot = orchestrator.snapshotSettings(AgentId.CODEX);
            String run = orchestrator.createQueuedRun(batch, new PlannedAttempt("ledger-from-scratch", LanguageId.JAVA,
                    AgentId.CODEX, "", ToolingProfile.BASELINE, 1, false), Duration.ofMinutes(2), snapshot, Map.of());
            settings.put("codex", Map.of("model", "gpt-5.2", "search", "true", "sandbox", "workspace-write"));
            var stored = repository.findRun(run).orElseThrow();
            var config = mapper.readTree(String.valueOf(stored.get("config_json")));
            assertEquals("gpt-5.1-codex", stored.get("model"));
            assertEquals("false", config.path("agentSettings").path("search").asString());
            assertEquals("read-only", config.path("agentSettings").path("sandbox").asString());
            assertEquals("disabled", config.path("skillState").asString());
        } finally {
            settings.put("codex", original);
            repository.updateExperimentStatus(batch, "cancelled", null);
        }
    }

    @Test
    void inFlightRunsCloseOnRecoverAndBackupIsWritten() throws Exception {
        String experimentId = UUID.randomUUID().toString();
        String runId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        jdbc.sql("""
                        INSERT INTO experiments(id, created_at, updated_at, status, name, summary, request_json, planned_attempts, concurrency, batch_number)
                        VALUES (:id, :now, :now, 'running', 'Batch 99', 'test', '{}', 1, 1, 99)
                        """)
                .param("id", experimentId)
                .param("now", now.toString())
                .update();
        jdbc.sql("""
                        INSERT INTO runs(id, experiment_id, task_id, category, language, agent, tooling_profile, attempt_number,
                                         run_number, batch_run_number, status, created_at, started_at, config_json, live_preview)
                        VALUES (:id, :experiment, 'unit-converter-bug-fix', 'bug_fix', 'java', 'claude-code', 'baseline', 1,
                                1, 1, 'agent_running', :now, :now, '{}', 'still going')
                        """)
                .param("id", runId)
                .param("experiment", experimentId)
                .param("now", now.toString())
                .update();

        experiments.recoverAfterRestart();

        Map<String, Object> run = repository.findRun(runId).orElseThrow();
        assertEquals(RunStatus.INFRASTRUCTURE_ERROR.id(), String.valueOf(run.get("status")));
        assertEquals("still going", String.valueOf(run.get("live_preview")));
        assertEquals("cancelled", String.valueOf(repository.findExperiment(experimentId).orElseThrow().get("status")));

        jdbc.sql("""
                        INSERT INTO runs(id, experiment_id, task_id, category, language, agent, tooling_profile, attempt_number,
                                         run_number, batch_run_number, status, created_at, started_at, config_json, live_preview)
                        VALUES (:id, :experiment, 'unit-converter-bug-fix', 'bug_fix', 'java', 'claude-code', 'baseline', 2,
                                2, 2, 'succeeded', :now, :now, '{}', '')
                        """)
                .param("id", UUID.randomUUID().toString())
                .param("experiment", experimentId)
                .param("now", now.toString())
                .update();
        assertTrue(repository.agentHasSuccessfulRun("claude-code"));
        assertFalse(repository.agentHasSuccessfulRun("gemini"));

        Path backup = backups.backupNow();
        assertNotNull(backup);
        assertTrue(Files.isRegularFile(backup));
        assertTrue(Files.size(backup) > 0);
    }

    @Test
    void pausedRunsSurviveRestart() {
        String experimentId = UUID.randomUUID().toString();
        String runId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        jdbc.sql("""
                        INSERT INTO experiments(id, created_at, updated_at, status, name, summary, request_json, planned_attempts, concurrency, batch_number)
                        VALUES (:id, :now, :now, 'paused', 'Batch 97', 'paused', '{}', 2, 1, 97)
                        """)
                .param("id", experimentId)
                .param("now", now.toString())
                .update();
        jdbc.sql("""
                        INSERT INTO runs(id, experiment_id, task_id, category, language, agent, tooling_profile, attempt_number,
                                         run_number, batch_run_number, status, created_at, started_at, config_json, live_preview)
                        VALUES (:id, :experiment, 'unit-converter-bug-fix', 'bug_fix', 'java', 'cursor', 'baseline', 1,
                                9701, 1, 'paused', :now, :now, '{}', 'waiting')
                        """)
                .param("id", runId)
                .param("experiment", experimentId)
                .param("now", now.toString())
                .update();
        jdbc.sql("""
                        INSERT INTO runs(id, experiment_id, task_id, category, language, agent, tooling_profile, attempt_number,
                                         run_number, batch_run_number, status, created_at, config_json)
                        VALUES (:id, :experiment, 'unit-converter-bug-fix', 'bug_fix', 'python', 'cursor', 'baseline', 1,
                                9702, 2, 'queued', :now, '{}')
                        """)
                .param("id", UUID.randomUUID().toString())
                .param("experiment", experimentId)
                .param("now", now.toString())
                .update();

        experiments.recoverAfterRestart();

        assertEquals("paused", String.valueOf(repository.findRun(runId).orElseThrow().get("status")));
        assertEquals("paused", String.valueOf(repository.findExperiment(experimentId).orElseThrow().get("status")));
    }

    @Test
    void perfSessionUpdateAllowsNullError() {
        String experimentId = UUID.randomUUID().toString();
        String runId = UUID.randomUUID().toString();
        String sessionId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        jdbc.sql("""
                        INSERT INTO experiments(id, created_at, updated_at, status, name, summary, request_json, planned_attempts, concurrency, batch_number)
                        VALUES (:id, :now, :now, 'succeeded', 'Batch 98', 'perf', '{}', 1, 1, 98)
                        """)
                .param("id", experimentId)
                .param("now", now.toString())
                .update();
        jdbc.sql("""
                        INSERT INTO runs(id, experiment_id, task_id, category, language, agent, tooling_profile, attempt_number,
                                         run_number, batch_run_number, status, created_at, started_at, config_json)
                        VALUES (:id, :experiment, 'unit-converter-bug-fix', 'bug_fix', 'java', 'cursor', 'baseline', 1,
                                9801, 1, 'succeeded', :now, :now, '{}')
                        """)
                .param("id", runId)
                .param("experiment", experimentId)
                .param("now", now.toString())
                .update();
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("id", sessionId);
        session.put("run_id", runId);
        session.put("created_at", now.toString());
        session.put("finished_at", null);
        session.put("status", "running");
        session.put("settings_json", "{}");
        session.put("tracks", "out_of_the_box");
        session.put("error", null);
        session.put("stdout_path", null);
        repository.insertPerfSession(session);

        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("finished_at", Instant.now().toString());
        patch.put("status", "succeeded");
        patch.put("error", null);
        patch.put("stdout_path", "/tmp/performance-stdout.log");
        repository.updatePerfSession(sessionId, patch);

        Map<String, Object> stored = repository.perfSessionsForRun(runId).get(0);
        assertEquals("succeeded", String.valueOf(stored.get("status")));
        assertEquals("/tmp/performance-stdout.log", String.valueOf(stored.get("stdout_path")));
    }
}
