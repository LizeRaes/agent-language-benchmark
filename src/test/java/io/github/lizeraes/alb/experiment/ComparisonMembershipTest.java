package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.persistence.RunRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.time.Duration;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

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

    @Autowired
    ExperimentDesignService designs;

    @Autowired
    ComparisonBuilderService builder;

    @Autowired
    JsonMapper json;

    @Test
    void archivesFavoritesWithoutLosingTheirStarOrEditableName() {
        var comparison = experiments.createGroup("Original name", null, List.of(), List.of());
        String id = (String) comparison.get("id");
        assertEquals(false, comparison.get("favorite"));
        assertEquals(false, comparison.get("archived"));
        experiments.updateComparisonPreferences(id, true, null);
        experiments.updateComparisonPreferences(id, null, true);
        assertEquals(false, experiments.listComparisons().stream().anyMatch(row -> id.equals(row.get("id"))));
        assertEquals(true, experiments.listComparisons(true).stream().anyMatch(row -> id.equals(row.get("id"))));
        var renamed = experiments.rename(id, "Renamed", null);
        assertEquals("Renamed", renamed.get("name"));
        assertEquals(true, renamed.get("archived"));
        var restored = experiments.updateComparisonPreferences(id, null, false);
        assertEquals(true, restored.get("favorite"));
        assertEquals(false, restored.get("archived"));
    }

    @Test
    void repeatedConfirmationReturnsPersistedReceiptAfterAddingExactEvidence() {
        var request = new ExperimentRequest(List.of("unit-converter-bug-fix"), List.of("python"), List.of("claude-code"),
                List.of(""), List.of("baseline"), 1, 1, Duration.ofMinutes(2), null, false,
                null, null, null, Map.of());
        var plan = builder.preview(request, List.of());
        var parameters = plan.configurations().getFirst().parameters();
        String run = insertRun(UUID.randomUUID().toString(), 1, 1501);
        var environment = new LinkedHashMap<>();
        environment.put("pythonVersion", parameters.get("pythonVersion"));
        environment.put("agentCliVersion", parameters.get("agentCliVersion"));
        jdbc.sql("UPDATE runs SET language = 'python', config_json = :config, environment_json = :environment WHERE id = :id")
                .param("id", run).param("config", json.writeValueAsString(parameters))
                .param("environment", json.writeValueAsString(environment)).update();

        var saved = builder.save(null, new ComparisonBuilderService.Draft("Reuse exact run", null, null, 0,
                null, plan), true);
        var options = new ComparisonBuilderService.Options(null, true, null, null);
        var review = builder.review(saved.id(), options);
        assertEquals(1, review.reuseCount());
        assertEquals(0, review.queueCount());
        String requestId = UUID.randomUUID().toString();
        var confirmed = builder.confirm(saved.id(), options, review.token(), requestId);
        assertNotNull(confirmed.receipt());
        assertEquals(List.of(run), confirmed.receipt().reusedRunIds());
        var retried = builder.confirm(saved.id(), options, review.token(), requestId);
        assertEquals(confirmed.receipt(), retried.receipt());
        assertEquals(List.of(run), repository.comparisonMembers(saved.id()));
    }

    @Test
    void comparisonCountsHistoricalMatchesWithoutRequiringTheCurrentTimeoutOrRuntime() {
        String batch = UUID.randomUUID().toString();
        Set<String> expected = new LinkedHashSet<>();
        var config = """
                {"historical":true,"skillState":"unknown","evaluatorVersion":"1","timeout":"PT20M"}
                """;
        for (int index = 1; index <= 5; index++) {
            String run = insertRun(batch, index, 1600 + index);
            if (index <= 4) expected.add(run);
            jdbc.sql("""
                    UPDATE runs SET language = 'typescript', agent = 'codex', model = :model,
                        config_json = :config, environment_json = '{"nodeVersion":"v25.7.0"}'
                    WHERE id = :id
                    """).param("config", config).param("model", index <= 4 ? null : "different-model")
                    .param("id", run).update();
        }

        var request = new ExperimentRequest(List.of("unit-converter-bug-fix"), List.of("typescript"), List.of("codex"),
                List.of(""), List.of("baseline"), 4, 1, Duration.ofMinutes(2), null, false,
                null, null, null, Map.of());
        var plan = builder.preview(request, List.of());
        var row = builder.coverage(new ComparisonBuilderService.Draft("Historical", null, null, 0, null, plan))
                .rows().getFirst();
        assertEquals(expected, Set.copyOf(row.available()));
        assertEquals(expected, Set.copyOf(row.contextDifferences()));

        var sources = new ComparisonBuilderService.Sources(List.of(), Map.of(), List.of(), row.available());
        var saved = builder.save(null, new ComparisonBuilderService.Draft("Historical", null, null, 0, sources, plan), true);
        var savedRow = builder.coverage(saved.draft()).rows().getFirst();
        assertEquals(0, savedRow.remaining());
        var runs = repository.listRuns(null, null, null, null, null, null, false, saved.id());
        assertEquals(expected, builder.primaryEvidence(saved.id(), runs).stream()
                .map(run -> run.get("id").toString()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void excludesInterventionsFromAllSourcesAndRestoresMembershipWhenCleared() {
        String batch = UUID.randomUUID().toString();
        String baseline = insertRun(batch, 1, 1801);
        String withSkill = insertRun(batch, 2, 1802);
        String withMcp = insertRun(batch, 3, 1803);
        jdbc.sql("UPDATE runs SET skill_id = 'git-example' WHERE id = :id").param("id", withSkill).update();
        jdbc.sql("""
                UPDATE runs SET config_json = '{"mcp":"example"}' WHERE id = :id
                """).param("id", withMcp).update();
        var all = List.of(baseline, withSkill, withMcp);
        var sources = new ComparisonBuilderService.Sources(List.of(withSkill), Map.of(batch, all), List.of(), List.of(withMcp), true, true);
        var draft = new ComparisonBuilderService.Draft("Baseline only", null, null, 0, sources, null);
        var saved = builder.save(null, draft, false);
        assertEquals(List.of(baseline), repository.comparisonMembers(saved.id()));
        assertEquals(Set.of(withSkill, withMcp), builder.coverage(saved.draft()).parameterExcluded().stream()
                .filter(all::contains).collect(java.util.stream.Collectors.toSet()));
        var restored = new ComparisonBuilderService.Sources(sources.manual(), sources.batches(), sources.excluded(), sources.matching(), false, false);
        builder.save(saved.id(), new ComparisonBuilderService.Draft(draft.name(), null, null, saved.draft().revision(), restored, null), false);
        assertEquals(Set.copyOf(all), Set.copyOf(repository.comparisonMembers(saved.id())));
    }

    @Test
    void editsEvidenceAndAppliesFinishedRunFilterWithoutLosingPendingMembership() {
        String batch = UUID.randomUUID().toString();
        String finished = insertRun(batch, 1, 1201);
        String pending = insertRun(batch, 2, 1202);
        jdbc.sql("UPDATE runs SET status = 'queued' WHERE id = :id").param("id", pending).update();
        var saved = designs.save(null, new ExperimentDesignService.Selection("Draft evidence", "", "Question", "Hypothesis",
                "runs", true, false, List.of(finished), List.of(batch), List.of(), null));
        assertEquals(2, repository.countComparisonRuns(saved.id()));
        assertEquals(1, ((List<?>) experiments.getComparison(saved.id()).get("runs")).size());

        var edited = designs.save(saved.id(), new ExperimentDesignService.Selection("Edited evidence", "", null, null,
                "runs", false, false, List.of(pending), List.of(), List.of(), null));
        assertEquals(saved.id(), edited.id());
        assertEquals(List.of(pending), edited.selection().runIds());
        assertEquals(List.of(pending), repository.comparisonMembers(edited.id()));
        assertEquals(1, ((List<?>) experiments.getComparison(edited.id()).get("runs")).size());
    }

    @Test
    void coverageSeparatesUnknownSettingsAndDifferentSkillRevisions() {
        var selected = Map.<String, Object>of("taskId", "ledger", "language", "java", "agent", "codex",
                "toolingProfile", "baseline", "skillId", "style", "skillState", "recorded", "skillFingerprint", "current");
        assertEquals(ExperimentDesignService.Match.EXACT, ExperimentDesignService.match(selected, selected));
        var historical = new LinkedHashMap<>(selected);
        historical.remove("skillFingerprint");
        assertEquals(ExperimentDesignService.Match.UNVERIFIED, ExperimentDesignService.match(selected, historical));
        historical.put("skillFingerprint", "old");
        assertEquals(ExperimentDesignService.Match.DIFFERENT, ExperimentDesignService.match(selected, historical));
        var planWithDefaultTimeout = new LinkedHashMap<>(selected);
        planWithDefaultTimeout.put("timeout", null);
        var completed = new LinkedHashMap<>(selected);
        completed.put("timeout", "PT2M");
        assertEquals(ExperimentDesignService.Match.EXACT, ExperimentDesignService.match(planWithDefaultTimeout, completed));
    }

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
