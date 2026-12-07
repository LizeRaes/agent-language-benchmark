package io.github.lizeraes.alb.persistence;

import io.github.lizeraes.alb.domain.RunStatus;
import io.github.lizeraes.alb.experiment.ExperimentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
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
