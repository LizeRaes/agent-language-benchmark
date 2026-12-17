package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.analysis.StatisticsService;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.persistence.DatabaseBackupService;
import io.github.lizeraes.alb.persistence.RunRepository;
import io.github.lizeraes.alb.experiment.ComparisonBuilderService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final RunRepository repository;
    private final ComparisonBuilderService builder;
    private final StatisticsService statistics;
    private final AlbProperties properties;
    private final DatabaseBackupService backups;

    public StatsController(
            RunRepository repository,
            StatisticsService statistics,
            AlbProperties properties,
            DatabaseBackupService backups,
            ComparisonBuilderService builder
    ) {
        this.repository = repository;
        this.builder = builder;
        this.statistics = statistics;
        this.properties = properties;
        this.backups = backups;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        Map<String, Object> counts = repository.overview();
        List<Map<String, Object>> runs = repository.listRuns(null, null, null, null, null, null)
                .stream()
                .filter(StatsController::countable)
                .toList();
        List<Map<String, Object>> metrics = repository.allMetrics();
        int successes = asInt(counts.get("successes"));
        int completed = asInt(counts.get("completed"));
        int total = asInt(counts.get("total_runs"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", properties.getVersion());
        body.put("attribution", properties.getAttribution());
        body.put("totalRuns", total);
        body.put("activeRuns", asInt(counts.get("active_runs")));
        body.put("runningRuns", asInt(counts.get("running_runs")));
        body.put("queuedRuns", asInt(counts.get("queued_runs")));
        body.put("invalidRuns", asInt(counts.get("invalid_runs")));
        body.put("successRate", statistics.successRate(successes, completed));
        body.put("tokens", statistics.summarize(metricValues(metrics, runs, null, "tokens.total")));
        body.put("costUsd", statistics.summarize(metricValues(metrics, runs, null, "cost.provider_reported_usd", "cost.estimated_usd")));
        body.put("agentTimeMs", statistics.summarize(metricValues(metrics, runs, null, "agent.wall_clock_ms")));
        body.put("currentJobs", runs.stream()
                .filter(run -> List.of("queued", "preparing", "agent_running", "evaluating").contains(String.valueOf(run.get("status"))))
                .toList());
        body.put("backup", backups.status());
        return body;
    }

    @GetMapping("/compare")
    public Map<String, Object> compare(
            @RequestParam(required = false) String experimentId,
            @RequestParam(required = false) String comparisonId,
            @RequestParam(required = false) String taskId,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String agent,
            @RequestParam(required = false) String model,
            @RequestParam(required = false) String category
    ) {
        List<Map<String, Object>> runs = builder.primaryEvidence(comparisonId,
                repository.listRuns(experimentId, taskId, language, agent, model, category, false, comparisonId))
                .stream()
                .filter(StatsController::countable)
                .toList();
        List<Map<String, Object>> metrics = comparisonId == null || comparisonId.isBlank()
                ? repository.allMetrics() : repository.comparisonMetrics(comparisonId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("experimentId", experimentId);
        body.put("sampleSize", runs.size());
        body.put("exploratory", runs.size() < 10);
        body.put("attribution", properties.getAttribution());
        body.put("version", properties.getVersion());
        body.put("note", "Comparisons are paired by equivalent task family when possible. Small samples are exploratory and do not support language-superiority claims.");
        body.put("successByLanguage", statistics.groupRates(runs, "language"));
        body.put("successByAgent", statistics.groupRates(runs, "agent"));
        body.put("successByTask", statistics.groupRates(runs, "task_id"));
        body.put("tokensByLanguage", groupedMetric(runs, metrics, "language", "tokens.total"));
        body.put("tokensByAgent", groupedMetric(runs, metrics, "agent", "tokens.total"));
        body.put("costByAgent", groupedMetric(runs, metrics, "agent", "cost.provider_reported_usd", "cost.estimated_usd"));
        body.put("timeByLanguage", groupedMetric(runs, metrics, "language", "agent.wall_clock_ms"));
        body.put("timeByAgent", groupedMetric(runs, metrics, "agent", "agent.wall_clock_ms"));
        body.put("latencyP95ByLanguage", groupedMetric(runs, metrics, "language", "runtime.p95_ms"));
        body.put("throughputByLanguage", groupedMetric(runs, metrics, "language", "runtime.throughput_ops"));
        body.put("memoryByLanguage", groupedMetric(runs, metrics, "language", "runtime.peak_memory_bytes"));
        body.put("repairCyclesByAgent", groupedMetric(runs, metrics, "agent", "agent.turns"));
        body.put("costVsPerformance", scatter(runs, metrics, "cost.estimated_usd", "runtime.p95_ms"));
        body.put("successVsTokens", successVs(runs, metrics, "tokens.total"));
        body.put("unbalanced", unbalanced(runs));
        return body;
    }

    private List<Map<String, Object>> groupedMetric(List<Map<String, Object>> runs, List<Map<String, Object>> metrics, String group, String... names) {
        Map<String, List<Double>> values = new LinkedHashMap<>();
        for (Map<String, Object> run : runs) {
            String key = String.valueOf(run.getOrDefault(group, "unknown"));
            Double value = firstMetric(metrics, String.valueOf(run.get("id")), names);
            values.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        values.forEach((key, list) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", key);
            row.putAll(statistics.summarize(list));
            rows.add(row);
        });
        return rows;
    }

    private List<Map<String, Object>> scatter(List<Map<String, Object>> runs, List<Map<String, Object>> metrics, String x, String y) {
        List<Map<String, Object>> points = new ArrayList<>();
        for (Map<String, Object> run : runs) {
            Double xv = firstMetric(metrics, String.valueOf(run.get("id")), x);
            Double yv = firstMetric(metrics, String.valueOf(run.get("id")), y);
            if (xv == null || yv == null) {
                continue;
            }
            points.add(Map.of(
                    "runId", run.get("id"),
                    "language", run.get("language"),
                    "agent", run.get("agent"),
                    "x", xv,
                    "y", yv
            ));
        }
        return points;
    }

    private List<Map<String, Object>> successVs(List<Map<String, Object>> runs, List<Map<String, Object>> metrics, String metric) {
        List<Map<String, Object>> points = new ArrayList<>();
        for (Map<String, Object> run : runs) {
            Double value = firstMetric(metrics, String.valueOf(run.get("id")), metric);
            points.add(Map.of(
                    "runId", run.get("id"),
                    "language", run.get("language"),
                    "agent", run.get("agent"),
                    "success", run.get("success"),
                    "tokens", value == null ? 0 : value
            ));
        }
        return points;
    }

    private List<Double> metricValues(List<Map<String, Object>> metrics, List<Map<String, Object>> runs, String successFilter, String... names) {
        List<Double> values = new ArrayList<>();
        for (Map<String, Object> run : runs) {
            if (successFilter != null && !successFilter.equals(String.valueOf(run.get("success")))) {
                continue;
            }
            Double value = firstMetric(metrics, String.valueOf(run.get("id")), names);
            if (value != null) {
                values.add(value);
            }
        }
        return values;
    }

    private Double firstMetric(List<Map<String, Object>> metrics, String runId, String... names) {
        for (String name : names) {
            for (Map<String, Object> metric : metrics) {
                if (runId.equals(String.valueOf(metric.get("run_id"))) && name.equals(String.valueOf(metric.get("name"))) && metric.get("value") != null) {
                    return ((Number) metric.get("value")).doubleValue();
                }
            }
        }
        return null;
    }

    private Map<String, Object> unbalanced(List<Map<String, Object>> runs) {
        long languages = runs.stream().map(run -> run.get("language")).distinct().count();
        long agents = runs.stream().map(run -> run.get("agent")).distinct().count();
        long tasks = runs.stream().map(run -> run.get("task_id")).distinct().count();
        boolean unbalanced = languages > 0 && agents > 0 && tasks > 0 && runs.size() < languages * agents * tasks;
        return Map.of(
                "flag", unbalanced,
                "languages", languages,
                "agents", agents,
                "tasks", tasks,
                "runs", runs.size()
        );
    }

    private static boolean countable(Map<String, Object> run) {
        String status = String.valueOf(run.get("status"));
        Object archived = run.get("archived");
        if (archived instanceof Number number && number.intValue() != 0) {
            return false;
        }
        return !"invalid".equals(status);
    }

    private int asInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return 0;
    }
}
