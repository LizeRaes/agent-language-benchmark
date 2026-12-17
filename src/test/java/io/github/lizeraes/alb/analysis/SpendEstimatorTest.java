package io.github.lizeraes.alb.analysis;

import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.config.AlbProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpendEstimatorTest {

    @Test
    void pricesKnownModelsAndSkipsMissingTokens() {
        Optional<Double> usd = SpendEstimator.usd("claude-sonnet-4-5-20250929", 1_000_000, 0, 0);
        assertEquals(2.00, usd.orElseThrow(), 1e-6);
        assertTrue(SpendEstimator.usd("claude-sonnet-4-5-20250929", 0, 0, 0).isEmpty());
        Optional<Double> composer = SpendEstimator.usd("composer-1.5", 1_000_000, 0, 0);
        assertEquals(3.50, composer.orElseThrow(), 1e-6);
        Optional<Double> cursor = SpendEstimator.usd(null, "cursor", 1_000_000, 0, 0);
        assertEquals(3.50, cursor.orElseThrow(), 1e-6);
        Optional<Double> codex = SpendEstimator.usd(null, "codex", 1_000_000, 0, 0);
        assertEquals(1.25, codex.orElseThrow(), 1e-6);
        assertTrue(SpendEstimator.usd("mystery-model", "codex", 1_000_000, 0, 0).isEmpty());
    }

    @Test
    void prefersTaskThenAgentSkillAndMcpAndBroadensWhenNecessary() {
        var target = new SpendEstimator.Key("task", "bug", "codex", "skill", "mcp", null);
        var otherTask = new SpendEstimator.Sample(new SpendEstimator.Key("other", "bug", "codex", "skill", "mcp", null), 9.0, 90.0);
        var otherCategory = new SpendEstimator.Sample(new SpendEstimator.Key("third", "feature", "codex", "skill", "mcp", null), 8.0, 80.0);
        var otherAgent = new SpendEstimator.Sample(new SpendEstimator.Key("task", "bug", "gemini", "skill", "mcp", null), 4.0, 40.0);
        var otherSkill = new SpendEstimator.Sample(new SpendEstimator.Key("task", "bug", "codex", "old", "mcp", null), 3.0, 30.0);
        var otherMcp = new SpendEstimator.Sample(new SpendEstimator.Key("task", "bug", "codex", "skill", "other", null), 2.0, 20.0);
        var exact = new SpendEstimator.Sample(target, 1.0, 10.0);
        assertEquals(1, SpendEstimator.forecastFor(target, List.of(otherTask, otherAgent, otherSkill, otherMcp, exact)).costUsd());
        assertEquals(20, SpendEstimator.forecastFor(target, List.of(otherTask, otherAgent, otherSkill, otherMcp)).agentSeconds());
        assertEquals(4, SpendEstimator.forecastFor(target, List.of(otherTask, otherAgent)).costUsd());
        assertEquals(9, SpendEstimator.forecastFor(target, List.of(otherCategory, otherTask)).costUsd());
        assertEquals(8, SpendEstimator.forecastFor(target, List.of(otherCategory)).costUsd());
        var cold = SpendEstimator.forecastFor(target, List.of());
        assertTrue(cold.assumedCost() && cold.assumedTime());
        assertTrue(cold.costUsd() > 0 && cold.agentSeconds() > 0);
    }

    @Test
    void estimatesCatalogTimesAcrossAgentsAndSettingsWithLabeledFallbacks() {
        var first = new SpendEstimator.Sample(new SpendEstimator.Key("task", "bug", "codex", "skill", "mcp", null), null, 10.0);
        var second = new SpendEstimator.Sample(new SpendEstimator.Key("task", "bug", "gemini", "without", "without", null), null, 30.0);
        var other = new SpendEstimator.Sample(new SpendEstimator.Key("other", "bug", "codex", "skill", "mcp", null), null, 50.0);
        var untimed = new SpendEstimator.Sample(first.key(), 1.0, null);
        var samples = List.of(first, second, other, untimed);

        assertEquals(new SpendEstimator.TaskTimeEstimate(20, 2, "task", false), SpendEstimator.taskTime("task", "bug", samples));
        assertEquals(new SpendEstimator.TaskTimeEstimate(30, 3, "category", false), SpendEstimator.taskTime("new", "bug", samples));
        assertEquals(new SpendEstimator.TaskTimeEstimate(30, 3, "all", false), SpendEstimator.taskTime("new", "feature", samples));
        assertEquals(new SpendEstimator.TaskTimeEstimate(60, 0, "assumption", false), SpendEstimator.taskTime("new", "bug", List.of(untimed)));
    }

    @Test
    void usesScaledTimeoutsOnlyUntilTheTaskHasCompletedDurations() {
        var target = new SpendEstimator.Key("task", "bug", "codex", "skill", "mcp", null);
        var timedOut = new SpendEstimator.Sample(target, null, 120.0, true);
        var otherTask = new SpendEstimator.Sample(new SpendEstimator.Key("other", "bug", "codex", "skill", "mcp", null), 1.0, 40.0);
        var otherAgent = new SpendEstimator.Sample(new SpendEstimator.Key("task", "bug", "gemini", "without", "without", null), 2.0, 150.0);
        assertEquals(new SpendEstimator.TaskTimeEstimate(180, 1, "task", true),
                SpendEstimator.taskTime("task", "bug", List.of(timedOut, otherTask)));
        assertEquals(180, SpendEstimator.forecastFor(target, List.of(timedOut, otherTask)).agentSeconds());
        assertEquals(new SpendEstimator.TaskTimeEstimate(150, 1, "task", false),
                SpendEstimator.taskTime("task", "bug", List.of(timedOut, otherTask, otherAgent)));
        assertEquals(150, SpendEstimator.forecastFor(target, List.of(timedOut, otherTask, otherAgent)).agentSeconds());
    }

    @Test
    void proratesInterruptedWorkAndKeepsQueuedForecastOutOfAccruedSpend() {
        var json = JsonMapper.builder().build();
        var estimator = new SpendEstimator(null, new TaskCatalog(new AlbProperties(), json), json);
        var completed = row("completed", "succeeded");
        completed.put("reported_usd", 0.9);
        completed.put("agent_ms", 60_000);
        var interrupted = row("interrupted", "cancelled");
        interrupted.put("agent_ms", 15_000);
        var afterRestart = row("restart", "cancelled");
        afterRestart.put("agent_started_at", "2026-12-17T00:00:00Z");
        afterRestart.put("agent_ended_at", "2026-12-17T07:00:00Z");
        afterRestart.put("last_cli_at", "2026-12-17T00:00:16Z");
        afterRestart.put("config_json", "{\"timeout\":\"PT20M\"}");
        var stopped = row("stopped", "cancelled");
        var queued = row("queued", "queued");
        var ledger = estimator.new Ledger(List.of(completed, interrupted, stopped, queued, afterRestart));
        assertEquals(0.225, ledger.run("interrupted", null).spentUsd(), 1e-9);
        assertEquals("elapsed", ledger.run("interrupted", null).method());
        assertEquals(0.24, ledger.run("restart", null).spentUsd(), 1e-9);
        assertEquals(0, ledger.run("stopped", null).total().costUsd());
        assertEquals(0, ledger.run("queued", null).spentUsd());
        assertEquals(0.9, ledger.run("queued", null).total().costUsd(), 1e-9);
        var batch = ledger.summarizeWhere(row -> true);
        assertEquals(1.365, batch.estimatedUsd(), 1e-9);
        assertEquals(2.265, batch.projectedUsd(), 1e-9);
        assertEquals(151, batch.agentSeconds());
        assertEquals(2, batch.imputedRuns());
    }

    private static Map<String, Object> row(String id, String status) {
        return new LinkedHashMap<>(Map.of("run_id", id, "status", status, "agent", "codex",
                "task_id", "unit-converter-bug-fix", "category", "bug_fix"));
    }
}
