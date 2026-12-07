package io.github.lizeraes.alb.analysis.comparison;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecisionSupportTest {

    private final ComparisonEngine engine = new ComparisonEngine();
    private final DecisionSupport support = new DecisionSupport(engine);

    @Test
    void interactionLeavesGapsForMissingAgentLanguageCells() {
        List<RunObservation> runs = List.of(
                run("a", "claude-code", "java", 40),
                run("b", "codex", "python", 80)
        );
        ComparisonReport report = engine.analyze(runs, query());
        support.attach(runs, query(), report);
        assertTrue(report.interaction.stream().anyMatch(point ->
                "claude-code".equals(point.agent) && "python".equals(point.language) && point.missing));
        assertTrue(report.interaction.stream().anyMatch(point ->
                "claude-code".equals(point.agent) && "java".equals(point.language) && !point.missing));
    }

    @Test
    void paretoMarksDominatedPoints() {
        List<RunObservation> runs = List.of(
                combo("cj", "claude-code", "java", 10, 5),
                combo("cp", "claude-code", "python", 100, 50),
                combo("xj", "codex", "java", 20, 4)
        );
        ComparisonReport report = engine.analyze(runs, query());
        support.attach(runs, query(), report);
        assertEquals(MetricCatalog.TOKENS, report.pareto.xMetric);
        assertTrue(report.pareto.points.stream().anyMatch(point -> point.onFrontier));
        ComparisonReport.ParetoPoint expensive = report.pareto.points.stream()
                .filter(point -> "python".equals(point.language))
                .findFirst()
                .orElseThrow();
        assertFalse(expensive.onFrontier);
    }

    @Test
    void interactionReportsPerMetricNAndSkipsMissingRuntime() {
        List<RunObservation> runs = List.of(
                RunObservation.builder().id("ok").agent("claude-code").language("java").taskId("t1")
                        .status("succeeded").success(1)
                        .metric("tokens.total", 40.0)
                        .metric("runtime.harness_wall_ms", 12.0)
                        .build(),
                RunObservation.builder().id("bare").agent("claude-code").language("java").taskId("t2")
                        .status("succeeded").success(1)
                        .metric("tokens.total", 50.0)
                        .build()
        );
        ComparisonQuery query = query();
        query.metrics = List.of(MetricCatalog.TOKENS, MetricCatalog.HARNESS_WALL, MetricCatalog.SUCCESS_RATE);
        ComparisonReport report = engine.analyze(runs, query);
        support.attach(runs, query, report);
        ComparisonReport.InteractionPoint point = report.interaction.stream()
                .filter(item -> "claude-code".equals(item.agent) && "java".equals(item.language) && !item.missing)
                .findFirst()
                .orElseThrow();
        assertEquals(2, point.nByMetric.get(MetricCatalog.TOKENS));
        assertEquals(1, point.nByMetric.get(MetricCatalog.HARNESS_WALL));
        assertEquals(12.0, point.raw.get(MetricCatalog.HARNESS_WALL));
    }

    @Test
    void guidelinesStayInsufficientWithoutSharedLanguageEvidence() {
        List<RunObservation> runs = List.of(run("a", "claude-code", "java", 40));
        ComparisonReport report = engine.analyze(runs, query());
        support.attach(runs, query(), report);
        assertTrue(report.guidelines.profiles.getFirst().cells.stream().allMatch(cell -> cell.insufficient || cell.lowEvidence));
    }

    private static ComparisonQuery query() {
        ComparisonQuery query = new ComparisonQuery();
        query.compare = "language";
        query.bootstrapSamples = 0;
        query.minTasks = 3;
        return query;
    }

    private static RunObservation run(String id, String agent, String language, double tokens) {
        return RunObservation.builder()
                .id(id)
                .agent(agent)
                .language(language)
                .taskId("t1")
                .metric("tokens.total", tokens)
                .metric("agent.wall_clock_ms", tokens * 10)
                .build();
    }

    private static RunObservation combo(String id, String agent, String language, double tokens, double time) {
        return RunObservation.builder()
                .id(id)
                .agent(agent)
                .language(language)
                .taskId("t1")
                .metric("tokens.total", tokens)
                .metric("agent.wall_clock_ms", time)
                .build();
    }
}
