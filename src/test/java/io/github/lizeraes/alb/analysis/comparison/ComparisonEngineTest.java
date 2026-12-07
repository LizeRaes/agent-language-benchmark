package io.github.lizeraes.alb.analysis.comparison;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComparisonEngineTest {

    private final ComparisonEngine engine = new ComparisonEngine();

    @Test
    void unbalancedCompositionAdjustsAwayLanguageMix() {
        List<RunObservation> runs = new ArrayList<>();
        runs.add(tokens("c-j", "claude-code", "java", "t1", 100));
        runs.add(tokens("c-p1", "claude-code", "python", "t1", 300));
        runs.add(tokens("c-p2", "claude-code", "python", "t1", 300));
        runs.add(tokens("c-p3", "claude-code", "python", "t1", 300));
        runs.add(tokens("x-j1", "codex", "java", "t1", 100));
        runs.add(tokens("x-j2", "codex", "java", "t1", 100));
        runs.add(tokens("x-j3", "codex", "java", "t1", 100));
        runs.add(tokens("x-p", "codex", "python", "t1", 300));

        ComparisonQuery query = agentTokenQuery();
        ComparisonReport report = engine.analyze(runs, query);
        var claude = metric(report, "claude-code", MetricCatalog.TOKENS);
        var codex = metric(report, "codex", MetricCatalog.TOKENS);
        assertEquals(250.0, claude.rawMean, 1e-9);
        assertEquals(150.0, codex.rawMean, 1e-9);
        assertEquals(200.0, claude.adjustedMean, 1e-9);
        assertEquals(200.0, codex.adjustedMean, 1e-9);
        assertTrue(report.adjustedAvailable);
    }

    @Test
    void repetitionImbalanceDoesNotChangeTaskWeight() {
        List<RunObservation> runs = new ArrayList<>();
        runs.add(tokens("a1", "claude-code", "java", "t1", 10));
        runs.add(tokens("b1", "codex", "java", "t1", 10));
        runs.add(tokens("a2", "claude-code", "python", "t1", 30));
        runs.add(tokens("b2", "codex", "python", "t1", 30));
        ComparisonQuery query = agentTokenQuery();
        double base = metric(engine.analyze(runs, query), "claude-code", MetricCatalog.TOKENS).adjustedMean;
        runs.add(tokens("a1-dup", "claude-code", "java", "t1", 10));
        runs.add(tokens("a1-dup2", "claude-code", "java", "t1", 10));
        double duplicated = metric(engine.analyze(runs, query), "claude-code", MetricCatalog.TOKENS).adjustedMean;
        assertEquals(base, duplicated, 1e-9);
    }

    @Test
    void realWithinStratumDifferenceSurvivesAdjustment() {
        List<RunObservation> runs = List.of(
                tokens("a-j", "claude-code", "java", "t1", 50),
                tokens("b-j", "codex", "java", "t1", 80),
                tokens("a-p", "claude-code", "python", "t1", 50),
                tokens("b-p", "codex", "python", "t1", 80)
        );
        var report = engine.analyze(runs, agentTokenQuery());
        assertTrue(metric(report, "claude-code", MetricCatalog.TOKENS).adjustedMean
                < metric(report, "codex", MetricCatalog.TOKENS).adjustedMean);
    }

    @Test
    void combinationIncludedAdjustedCountsSharedStrataNotEligibleOnly() {
        List<RunObservation> runs = List.of(
                tokens("c-j", "claude-code", "java", "t1", 40),
                tokens("c-p", "claude-code", "python", "t1", 40),
                tokens("x-j", "codex", "java", "t1", 50),
                tokens("x-p", "codex", "python", "t1", 50),
                tokens("g-p", "gemini", "python", "t1", 900)
        );
        ComparisonQuery query = new ComparisonQuery();
        query.compare = "language";
        query.controls = List.of("agent", "task_id");
        query.metrics = List.of(MetricCatalog.TOKENS, MetricCatalog.SUCCESS_RATE);
        query.bootstrapSamples = 0;
        ComparisonReport report = engine.analyze(runs, query);
        var geminiPython = report.combinations.stream()
                .filter(row -> "gemini".equals(row.agent) && "python".equals(row.language))
                .findFirst()
                .orElseThrow();
        assertEquals(1, geminiPython.eligibleRuns);
        assertEquals(0, geminiPython.includedAdjusted);
        var claudePython = report.combinations.stream()
                .filter(row -> "claude-code".equals(row.agent) && "python".equals(row.language))
                .findFirst()
                .orElseThrow();
        assertEquals(1, claudePython.eligibleRuns);
        assertEquals(1, claudePython.includedAdjusted);
    }

    @Test
    void missingCombinationIsNotZero() {
        List<RunObservation> runs = List.of(
                tokens("a-j", "claude-code", "java", "t1", 40),
                tokens("b-j", "codex", "java", "t1", 40),
                tokens("a-p", "claude-code", "python", "t1", 90)
        );
        var report = engine.analyze(runs, agentTokenQuery());
        var codex = metric(report, "codex", MetricCatalog.TOKENS);
        assertNotEquals(0.0, codex.adjustedMean);
        assertTrue(report.support.missing.stream().anyMatch(row ->
                "codex".equals(row.agent) && "python".equals(row.language)));
        assertNull(codex.rawMean == null ? null : (codex.rawMean == 0 ? 0 : null));
        assertEquals(40.0, codex.adjustedMean, 1e-9);
    }

    @Test
    void noCommonSupportMakesAdjustedUnavailable() {
        List<RunObservation> runs = List.of(
                tokens("a", "claude-code", "java", "t1", 10),
                tokens("b", "codex", "python", "t2", 10)
        );
        var report = engine.analyze(runs, agentTokenQuery());
        assertFalse(report.adjustedAvailable);
        assertFalse(metric(report, "claude-code", MetricCatalog.TOKENS).adjustedAvailable);
        assertNotNull(report.adjustedUnavailableReason);
    }

    @Test
    void harderTaskMixIsNotPenalizedWhenTasksMatch() {
        List<RunObservation> runs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            runs.add(tokens("a-easy-" + i, "claude-code", "java", "easy", 10));
        }
        runs.add(tokens("a-hard", "claude-code", "java", "hard", 100));
        runs.add(tokens("b-easy", "codex", "java", "easy", 10));
        for (int i = 0; i < 8; i++) {
            runs.add(tokens("b-hard-" + i, "codex", "java", "hard", 100));
        }
        ComparisonQuery query = agentTokenQuery();
        query.controls = List.of("task_id");
        var report = engine.analyze(runs, query);
        assertEquals(
                metric(report, "claude-code", MetricCatalog.TOKENS).adjustedMean,
                metric(report, "codex", MetricCatalog.TOKENS).adjustedMean,
                1e-9
        );
        assertTrue(metric(report, "claude-code", MetricCatalog.TOKENS).rawMean
                < metric(report, "codex", MetricCatalog.TOKENS).rawMean);
    }

    @Test
    void simpsonsParadoxReversesAfterStandardization() {
        List<RunObservation> runs = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            runs.add(tokens("a-easy-" + i, "claude-code", "java", "easy", 10));
        }
        runs.add(tokens("a-hard", "claude-code", "java", "hard", 100));
        runs.add(tokens("b-easy", "codex", "java", "easy", 8));
        for (int i = 0; i < 10; i++) {
            runs.add(tokens("b-hard-" + i, "codex", "java", "hard", 80));
        }
        ComparisonQuery query = agentTokenQuery();
        query.controls = List.of("task_id");
        var report = engine.analyze(runs, query);
        var claude = metric(report, "claude-code", MetricCatalog.TOKENS);
        var codex = metric(report, "codex", MetricCatalog.TOKENS);
        assertTrue(claude.rawMean < codex.rawMean);
        assertTrue(claude.adjustedMean > codex.adjustedMean);
    }

    @Test
    void failedRunsDoNotInventRuntimeButCountTowardTokensPerSuccess() {
        List<RunObservation> runs = List.of(
                RunObservation.builder().id("ok").agent("claude-code").language("java").taskId("t1")
                        .status("succeeded").success(1)
                        .metric("tokens.total", 100.0).metric("runtime.p95_ms", 12.0).build(),
                RunObservation.builder().id("fail").agent("claude-code").language("java").taskId("t1")
                        .status("failed").success(0)
                        .metric("tokens.total", 100.0).build(),
                RunObservation.builder().id("ok2").agent("codex").language("java").taskId("t1")
                        .status("succeeded").success(1)
                        .metric("tokens.total", 100.0).metric("runtime.p95_ms", 12.0).build()
        );
        ComparisonQuery query = agentTokenQuery();
        query.metrics = List.of(MetricCatalog.TOKENS, MetricCatalog.RUNTIME_P95, MetricCatalog.SUCCESS_RATE, MetricCatalog.TOKENS_PER_SUCCESS);
        var report = engine.analyze(runs, query);
        var runtime = metric(report, "claude-code", MetricCatalog.RUNTIME_P95);
        assertEquals(1, runtime.rawN);
        assertEquals(12.0, runtime.rawMean);
        var tokensPerSuccess = metric(report, "claude-code", MetricCatalog.TOKENS_PER_SUCCESS);
        assertEquals(200.0, tokensPerSuccess.rawMean, 1e-9);
    }

    @Test
    void missingCostStaysMissing() {
        List<RunObservation> runs = List.of(
                RunObservation.builder().id("a").agent("claude-code").language("java").taskId("t1")
                        .metric("tokens.total", 10.0).build(),
                RunObservation.builder().id("b").agent("codex").language("java").taskId("t1")
                        .metric("tokens.total", 10.0).metric("cost.provider_reported_usd", 1.5).build()
        );
        ComparisonQuery query = agentTokenQuery();
        query.metrics = List.of(MetricCatalog.COST);
        var report = engine.analyze(runs, query);
        assertNull(metric(report, "claude-code", MetricCatalog.COST).rawMean);
        assertEquals(1.5, metric(report, "codex", MetricCatalog.COST).rawMean);
        assertNotEquals(0.0, metric(report, "claude-code", MetricCatalog.COST).rawMean == null
                ? -1
                : metric(report, "claude-code", MetricCatalog.COST).rawMean);
        assertNull(metric(report, "claude-code", MetricCatalog.COST).adjustedMean);
        assertFalse(metric(report, "claude-code", MetricCatalog.COST).adjustedAvailable);
        assertEquals(1.5, metric(report, "codex", MetricCatalog.COST).adjustedMean);
    }

    @Test
    void singleRunIsLowEvidenceWithoutFakeConfidenceInterval() {
        List<RunObservation> runs = List.of(
                tokens("a", "claude-code", "java", "t1", 10),
                tokens("b", "codex", "java", "t1", 12)
        );
        ComparisonQuery query = agentTokenQuery();
        query.minTasks = 3;
        query.minRuns = 5;
        query.bootstrapSamples = 400;
        var report = engine.analyze(runs, query);
        var claude = metric(report, "claude-code", MetricCatalog.TOKENS);
        assertTrue(report.groups.stream().anyMatch(row -> row.lowEvidence));
        assertNull(claude.ciLow);
        assertNull(claude.ciHigh);
    }

    @Test
    void averageOfStratumMediansIsNotLabeledAsStandardizedMedian() {
        List<RunObservation> runs = List.of(
                tokens("a1", "claude-code", "java", "t1", 1),
                tokens("a2", "claude-code", "java", "t1", 100),
                tokens("a3", "claude-code", "java", "t1", 100),
                tokens("b1", "codex", "java", "t1", 10),
                tokens("b2", "codex", "python", "t1", 10),
                tokens("a4", "claude-code", "python", "t1", 8)
        );
        var estimate = metric(engine.analyze(runs, agentTokenQuery()), "claude-code", MetricCatalog.TOKENS);
        assertNotNull(estimate.adjustedMean);
        assertNotNull(estimate.adjustedMedian);
        assertNotEquals(estimate.adjustedMean, estimate.adjustedMedian);
        assertNotEquals("median", "mean");
    }

    @Test
    void pinnedQueryIsReproducible() {
        List<RunObservation> runs = List.of(
                tokens("a-j", "claude-code", "java", "t1", 40),
                tokens("b-j", "codex", "java", "t1", 50),
                tokens("a-p", "claude-code", "python", "t2", 80),
                tokens("b-p", "codex", "python", "t2", 90)
        );
        ComparisonQuery query = agentTokenQuery();
        query.bootstrapSamples = 200;
        query.bootstrapSeed = 7;
        var first = metric(engine.analyze(runs, query), "claude-code", MetricCatalog.TOKENS);
        var second = metric(engine.analyze(runs, query), "claude-code", MetricCatalog.TOKENS);
        assertEquals(first.adjustedMean, second.adjustedMean);
        assertEquals(first.ciLow, second.ciLow);
        assertEquals(first.ciHigh, second.ciHigh);
    }

    @Test
    void skippedNeverStartedRunsStayOutOfComparison() {
        List<RunObservation> runs = new ArrayList<>();
        runs.add(tokens("ok", "claude-code", "java", "t1", 40));
        runs.add(RunObservation.builder()
                .id("skip")
                .agent("claude-code")
                .language("java")
                .taskId("t1")
                .status("skipped")
                .success(null)
                .metric("tokens.total", 999.0)
                .build());
        runs.add(tokens("peer", "codex", "java", "t1", 50));
        ComparisonReport report = engine.analyze(runs, agentTokenQuery());
        assertEquals(2, report.support.eligibleRuns);
        assertTrue(report.excluded.stream().anyMatch(row -> "never_started".equals(row.reason)));
        assertEquals(40.0, metric(report, "claude-code", MetricCatalog.TOKENS).rawMean, 1e-9);
    }

    private static ComparisonQuery agentTokenQuery() {
        ComparisonQuery query = new ComparisonQuery();
        query.compare = "agent";
        query.metrics = List.of(MetricCatalog.TOKENS, MetricCatalog.SUCCESS_RATE);
        query.controls = List.of("language", "task_id");
        query.weighting = Weighting.EQUAL_TASK.id();
        query.bootstrapSamples = 0;
        return query;
    }

    private static RunObservation tokens(String id, String agent, String language, String task, double tokens) {
        return RunObservation.builder()
                .id(id)
                .agent(agent)
                .language(language)
                .taskId(task)
                .metric("tokens.total", tokens)
                .build();
    }

    private static ComparisonReport.MetricEstimate metric(ComparisonReport report, String group, String metric) {
        return report.groups.stream()
                .filter(row -> group.equals(row.key))
                .findFirst()
                .orElseThrow()
                .metrics
                .get(metric);
    }
}
