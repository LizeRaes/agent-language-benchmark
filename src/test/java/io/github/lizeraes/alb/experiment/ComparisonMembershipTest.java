package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.persistence.RunRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
class ComparisonMembershipTest {

    static final Path TEMP;

    static {
        try {
            TEMP = Files.createTempDirectory("alb-membership");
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

    @Test
    void comparisonKeepsEachRunOnceWhenAddingRunsAndBatches() {
        String batchA = UUID.randomUUID().toString();
        String batchB = UUID.randomUUID().toString();
        String runA1 = insertRun(batchA, 1, 101);
        String runA2 = insertRun(batchA, 2, 102);
        String runB1 = insertRun(batchB, 1, 201);

        Map<String, Object> created = experiments.createGroup(
                "Once only",
                null,
                List.of(runA1, runA1, runA2),
                List.of(batchA)
        );
        String comparisonId = String.valueOf(created.get("id"));
        assertEquals(2, repository.countComparisonRuns(comparisonId));

        experiments.addRuns(comparisonId, List.of(runA1, runA2, runB1), List.of(batchA, batchB, batchA));
        assertEquals(3, repository.countComparisonRuns(comparisonId));
    }

    private String insertRun(String experimentId, int index, int runNumber) {
        ensureBatch(experimentId, index);
        String runId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        jdbc.sql("""
                        INSERT INTO runs(id, experiment_id, task_id, category, language, agent, tooling_profile, attempt_number,
                                         run_number, batch_run_number, status, created_at, config_json)
                        VALUES (:id, :experiment, 'unit-converter-bug-fix', 'bug_fix', 'java', 'claude-code', 'baseline', 1,
                                :run_number, :index, 'succeeded', :now, '{}')
                        """)
                .param("id", runId)
                .param("experiment", experimentId)
                .param("run_number", runNumber)
                .param("index", index)
                .param("now", now.toString())
                .update();
        return runId;
    }

    private void ensureBatch(String experimentId, int index) {
        if (index != 1) {
            return;
        }
        Instant now = Instant.now();
        jdbc.sql("""
                        INSERT INTO experiments(id, created_at, updated_at, status, name, summary, request_json, planned_attempts, concurrency, batch_number)
                        VALUES (:id, :now, :now, 'succeeded', 'Batch', 'test', '{}', 2, 1, :n)
                        """)
                .param("id", experimentId)
                .param("now", now.toString())
                .param("n", Math.abs(experimentId.hashCode()) % 10_000)
                .update();
    }
}
