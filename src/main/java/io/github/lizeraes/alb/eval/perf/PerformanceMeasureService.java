package io.github.lizeraes.alb.eval.perf;

import io.github.lizeraes.alb.artifact.ArtifactStore;
import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.experiment.RunViews;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.catalog.TaskPerformanceSpec;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.MetricSource;
import io.github.lizeraes.alb.domain.MetricValue;
import io.github.lizeraes.alb.domain.RunStatus;
import io.github.lizeraes.alb.eval.PerformanceParser;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.CommandResult;
import io.github.lizeraes.alb.execution.WorkspaceService;
import io.github.lizeraes.alb.experiment.LiveProgressService;
import io.github.lizeraes.alb.experiment.PerformanceSettings;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Post-hoc (and launch-time) application benchmarks. Each harness pass is a
 * session stored on the agent run so parameters can change without regenerating code.
 */
@Service
public class PerformanceMeasureService {

    private static final Logger log = LoggerFactory.getLogger(PerformanceMeasureService.class);

    private final RunRepository repository;
    private final TaskCatalog catalog;
    private final WorkspaceService workspaces;
    private final ArtifactStore artifacts;
    private final PerformanceHarness harness;
    private final LiveProgressService live;
    private final AlbProperties properties;
    private final JsonMapper jsonMapper;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final ConcurrentHashMap<String, Job> jobs = new ConcurrentHashMap<>();

    public PerformanceMeasureService(
            RunRepository repository,
            TaskCatalog catalog,
            WorkspaceService workspaces,
            ArtifactStore artifacts,
            PerformanceHarness harness,
            LiveProgressService live,
            AlbProperties properties,
            JsonMapper jsonMapper
    ) {
        this.repository = repository;
        this.catalog = catalog;
        this.workspaces = workspaces;
        this.artifacts = artifacts;
        this.harness = harness;
        this.live = live;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    public record Job(
            String id,
            String status,
            int total,
            int done,
            int failed,
            String currentRunId,
            String message,
            List<Map<String, Object>> results
    ) {
    }

    public record SessionResult(String sessionId, String runId, boolean ok, String error, List<MetricValue> metrics) {
    }

    public Map<String, Object> start(List<String> runIds, PerformanceSettings settings) {
        PerformanceSettings request = forceEnabled(settings);
        LinkedHashMap<String, Boolean> unique = new LinkedHashMap<>();
        for (String runId : runIds == null ? List.<String>of() : runIds) {
            if (runId != null && !runId.isBlank()) {
                unique.put(runId, true);
            }
        }
        List<String> ordered = unique.keySet().stream()
                .filter(id -> repository.findRun(id).map(row -> skipReason(row) == null).orElse(false))
                .toList();
        if (ordered.isEmpty()) {
            throw new IllegalArgumentException("The selected runs have no measurable stored program with a configured performance command.");
        }
        String jobId = UUID.randomUUID().toString();
        Job job = new Job(jobId, "running", ordered.size(), 0, 0, null, "Starting", new ArrayList<>());
        jobs.put(jobId, job);
        executor.submit(() -> runJob(jobId, ordered, request));
        return jobView(job);
    }

    public Map<String, Object> job(String id) {
        Job job = jobs.get(id);
        if (job == null) {
            throw new IllegalArgumentException("Unknown performance job");
        }
        return jobView(job);
    }

    public SessionResult measurePrepared(
            String runId,
            TaskDefinition task,
            LanguageId language,
            Path evalWorkspace,
            Duration timeout,
            CancellationToken cancellation,
            PerformanceSettings settings,
            long seed,
            boolean mergeIntoRunMetrics
    ) throws Exception {
        return execute(runId, task, language, evalWorkspace, timeout, cancellation, settings, seed, mergeIntoRunMetrics);
    }

    public Map<String, Object> snapshot(List<String> runIds) {
        Map<String, Object> body = new LinkedHashMap<>();
        List<Map<String, Object>> runs = new ArrayList<>();
        for (String runId : runIds == null ? List.<String>of() : runIds) {
            Map<String, Object> row = repository.findRun(runId).orElse(null);
            if (row == null) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", runId);
            item.put("taskId", row.get("task_id"));
            item.put("language", row.get("language"));
            item.put("skillId", row.get("skill_id"));
            item.put("languageKey", SkillLabels.variantId(
                    String.valueOf(row.getOrDefault("language", "")),
                    row.get("skill_id") == null ? null : String.valueOf(row.get("skill_id"))
            ));
            item.put("languageLabel", RunViews.languageLabel(row));
            item.put("agent", row.get("agent"));
            item.put("status", row.get("status"));
            item.put("success", row.get("success"));
            item.put("run_number", row.get("run_number"));
            item.put("batch_number", row.get("batch_number"));
            item.put("batch_run_number", row.get("batch_run_number"));
            String skip = skipReason(row);
            item.put("eligible", skip == null);
            item.put("skipReason", skip);
            List<Map<String, Object>> sessions = decorateSessions(runId);
            item.put("sessions", sessions);
            item.put("lastSession", sessions.isEmpty() ? null : sessions.get(0));
            runs.add(item);
        }
        body.put("runs", runs);
        body.put("eligible", runs.stream().filter(run -> Boolean.TRUE.equals(run.get("eligible"))).count());
        body.put("observedMetrics", repository.observedRuntimeMetricNames());
        return body;
    }

    public List<Map<String, Object>> sessionsForRun(String runId) {
        return decorateSessions(runId);
    }

    public List<String> expand(String runId, String batchId, String comparisonId) {
        if (runId != null && !runId.isBlank()) {
            return List.of(runId);
        }
        List<Map<String, Object>> rows;
        if (batchId != null && !batchId.isBlank()) {
            rows = repository.listRuns(batchId, null, null, null, null, null, false, null);
        } else if (comparisonId != null && !comparisonId.isBlank()) {
            rows = repository.listRuns(null, null, null, null, null, null, false, comparisonId);
        } else {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            ids.add(String.valueOf(row.get("id")));
        }
        return ids;
    }

    private void runJob(String jobId, List<String> runIds, PerformanceSettings settings) {
        int done = 0;
        int failed = 0;
        List<Map<String, Object>> results = new ArrayList<>();
        for (String runId : runIds) {
            updateJob(jobId, "running", runIds.size(), done, failed, runId, "Measuring " + runId, results);
            try {
                SessionResult result = measureExisting(runId, settings, new CancellationToken());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("runId", runId);
                row.put("sessionId", result.sessionId());
                row.put("ok", result.ok());
                row.put("error", result.error());
                row.put("metrics", result.metrics().size());
                results.add(row);
                if (result.ok()) {
                    done++;
                } else {
                    failed++;
                }
            } catch (Exception e) {
                log.warn("Performance measure failed for {}", runId, e);
                failed++;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("runId", runId);
                row.put("ok", false);
                row.put("error", e.getMessage());
                results.add(row);
            }
        }
        updateJob(jobId, "succeeded", runIds.size(), done, failed, null,
                failed == 0 ? "Finished" : failed + " run" + (failed == 1 ? "" : "s") + " failed",
                results);
    }

    private SessionResult measureExisting(String runId, PerformanceSettings settings, CancellationToken cancellation) throws Exception {
        Map<String, Object> run = repository.findRun(runId).orElseThrow(() -> new IllegalArgumentException("Unknown run"));
        String skip = skipReason(run);
        if (skip != null) {
            throw new IllegalStateException(skip);
        }
        TaskDefinition task = catalog.require(String.valueOf(run.get("task_id")));
        LanguageId language = LanguageId.fromId(String.valueOf(run.get("language")));
        Path eval = evalWorkspace(run, task, language);
        long seed = Math.abs(runId.hashCode() * 31L + Instant.now().toEpochMilli());
        return execute(runId, task, language, eval, properties.getDefaultTimeout(), cancellation, settings, seed, true);
    }

    private SessionResult execute(
            String runId,
            TaskDefinition task,
            LanguageId language,
            Path evalWorkspace,
            Duration timeout,
            CancellationToken cancellation,
            PerformanceSettings settings,
            long seed,
            boolean mergeIntoRunMetrics
    ) throws Exception {
        String sessionId = UUID.randomUUID().toString();
        Instant started = Instant.now();
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("id", sessionId);
        session.put("run_id", runId);
        session.put("created_at", started.toString());
        session.put("finished_at", null);
        session.put("status", "running");
        session.put("settings_json", jsonMapper.writeValueAsString(settings));
        session.put("tracks", String.join(",", settings.tracks()));
        session.put("error", null);
        session.put("stdout_path", null);
        repository.insertPerfSession(session);
        Path sessionOut = artifacts.resolve(runId, "performance-" + sessionId + "-stdout.log");
        Path sessionErr = artifacts.resolve(runId, "performance-" + sessionId + "-stderr.log");
        List<String> tracks = settings.measureTracks(mergeIntoRunMetrics ? false : agentOptimized(runId));
        TaskPerformanceSpec spec = task.performance();
        boolean wrote = false;
        String error = null;
        try {
            for (String track : tracks) {
                if (!mergeIntoRunMetrics) {
                    live.setStatus(runId, RunStatus.EVALUATING.id(), "Measuring " + track.replace('_', ' '));
                }
                for (int fork = 1; fork <= settings.forks(); fork++) {
                    Path forkOut = artifacts.resolve(runId, "performance-" + sessionId + "-" + track + "-fork-" + fork + "-stdout.log");
                    Path forkErr = artifacts.resolve(runId, "performance-" + sessionId + "-" + track + "-fork-" + fork + "-stderr.log");
                    CommandResult measured = harness.measure(
                            task, language, evalWorkspace, forkOut, forkErr, timeout, cancellation, settings, spec, track, fork, seed + fork
                    );
                    if (measured == null) {
                        error = "This language has no performance command.";
                        wrote = false;
                        break;
                    }
                    appendLog(forkOut, sessionOut);
                    appendLog(forkErr, sessionErr);
                    wrote = true;
                }
                if (error != null) {
                    break;
                }
            }
        } catch (Exception e) {
            error = e.getMessage();
            wrote = false;
        }
        List<MetricValue> metrics = wrote ? PerformanceParser.parse(sessionOut, jsonMapper) : List.of();
        if (wrote) {
            Path canonicalOut = artifacts.resolve(runId, "performance-stdout.log");
            Path canonicalErr = artifacts.resolve(runId, "performance-stderr.log");
            Files.copy(sessionOut, canonicalOut, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            if (Files.isRegularFile(sessionErr)) {
                Files.copy(sessionErr, canonicalErr, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            persistArtifact(runId, "performance-stdout", canonicalOut);
            persistArtifact(runId, "performance-stderr", canonicalErr);
        }
        repository.replacePerfMetrics(sessionId, metrics);
        Map<String, Object> finished = new LinkedHashMap<>();
        finished.put("finished_at", Instant.now().toString());
        finished.put("status", wrote && error == null ? "succeeded" : "failed");
        finished.put("error", error);
        finished.put("stdout_path", artifacts.reference(sessionOut));
        repository.updatePerfSession(sessionId, finished);
        if (mergeIntoRunMetrics && wrote) {
            mergeRuntimeMetrics(runId, metrics);
        }
        return new SessionResult(sessionId, runId, wrote && error == null, error, metrics);
    }

    private void mergeRuntimeMetrics(String runId, List<MetricValue> runtime) {
        List<MetricValue> next = new ArrayList<>();
        for (Map<String, Object> existing : repository.metricsFor(runId)) {
            String name = String.valueOf(existing.get("name"));
            if (name.startsWith("runtime.") || name.startsWith("track.")) {
                continue;
            }
            Object raw = existing.get("value");
            Double value = raw instanceof Number number ? number.doubleValue() : null;
            next.add(new MetricValue(
                    name,
                    value,
                    existing.get("unit") == null ? null : String.valueOf(existing.get("unit")),
                    MetricSource.fromId(String.valueOf(existing.get("source"))),
                    existing.get("explanation") == null ? null : String.valueOf(existing.get("explanation"))
            ));
        }
        next.addAll(runtime);
        repository.replaceMetrics(runId, next);
    }

    private String skipReason(Map<String, Object> run) {
        String status = String.valueOf(run.getOrDefault("status", ""));
        if (!List.of("succeeded", "failed", "timed_out", "cancelled").contains(status)) {
            return "Run is not finished far enough to measure.";
        }
        String taskId = String.valueOf(run.get("task_id"));
        var task = catalog.find(taskId).orElse(null);
        if (task == null) {
            return "Task definition is unavailable.";
        }
        var languageSpec = task.languages().entrySet().stream()
                .filter(entry -> entry.getKey().id().equals(run.get("language"))).map(Map.Entry::getValue)
                .findFirst().orElse(null);
        if (languageSpec == null || languageSpec.performanceCommand() == null || languageSpec.performanceCommand().isBlank()) {
            return "No performance harness for this task and language.";
        }
        String runId = String.valueOf(run.get("id"));
        if (!Files.isDirectory(workspaces.existing(runId, "agent")) && !Files.isDirectory(workspaces.existing(runId, "eval"))) {
            return "Stored workspace is unavailable.";
        }
        return null;
    }

    private Path evalWorkspace(Map<String, Object> run, TaskDefinition task, LanguageId language) throws Exception {
        String runId = String.valueOf(run.get("id"));
        Path conventional = workspaces.existing(runId, "eval");
        if (Files.isDirectory(conventional)) {
            return conventional;
        }
        Path agent = workspaces.existing(runId, "agent");
        Path eval = workspaces.createEvalWorkspace(runId, agent, task, language);
        repository.updateRun(runId, Map.of("eval_workspace_path", "workspaces/" + runId + "/eval"));
        return eval;
    }

    private boolean agentOptimized(String runId) {
        Map<String, Object> run = repository.findRun(runId).orElse(Map.of());
        Object config = run.get("config_json");
        if (config == null) {
            return false;
        }
        try {
            var node = jsonMapper.readTree(String.valueOf(config));
            return node.path("agentOptimized").asBoolean(false)
                    || PerformanceSettings.AGENT_OPTIMIZED.equals(node.path("performanceTrack").asString(""));
        } catch (Exception e) {
            return false;
        }
    }

    private List<Map<String, Object>> decorateSessions(String runId) {
        List<Map<String, Object>> sessions = repository.perfSessionsForRun(runId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> session : sessions) {
            Map<String, Object> row = new LinkedHashMap<>(session);
            row.put("metrics", repository.perfMetricsForSession(String.valueOf(session.get("id"))));
            out.add(row);
        }
        if (out.isEmpty()) {
            importLegacy(runId).ifPresent(out::add);
        }
        return out;
    }

    private java.util.Optional<Map<String, Object>> importLegacy(String runId) {
        try {
            Path log = artifacts.runDir(runId).resolve("performance-stdout.log");
            if (!Files.isRegularFile(log)) {
                return java.util.Optional.empty();
            }
            List<MetricValue> metrics = PerformanceParser.parse(log, jsonMapper);
            if (metrics.isEmpty()) {
                return java.util.Optional.empty();
            }
            String sessionId = "imported-" + runId;
            if (!repository.perfSessionsForRun(runId).isEmpty()) {
                return java.util.Optional.empty();
            }
            Map<String, Object> imported = new LinkedHashMap<>();
            imported.put("id", sessionId);
            imported.put("run_id", runId);
            imported.put("created_at", Instant.now().toString());
            imported.put("finished_at", Instant.now().toString());
            imported.put("status", "succeeded");
            imported.put("settings_json", "{\"imported\":true}");
            imported.put("tracks", "out_of_the_box");
            imported.put("error", null);
            imported.put("stdout_path", artifacts.reference(log));
            repository.insertPerfSession(imported);
            repository.replacePerfMetrics(sessionId, metrics);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", sessionId);
            row.put("run_id", runId);
            row.put("status", "succeeded");
            row.put("imported", true);
            row.put("metrics", repository.perfMetricsForSession(sessionId));
            return java.util.Optional.of(row);
        } catch (Exception e) {
            return java.util.Optional.empty();
        }
    }

    private void persistArtifact(String runId, String kind, Path path) throws Exception {
        if (path == null || !Files.isRegularFile(path)) {
            return;
        }
        repository.upsertArtifact(runId, kind, artifacts.reference(path), "text/plain", Files.size(path), artifacts.sha256(path));
    }

    private static void appendLog(Path from, Path to) throws Exception {
        if (from == null || !Files.isRegularFile(from)) {
            return;
        }
        Files.createDirectories(to.getParent());
        String chunk = Files.readString(from);
        if (chunk.isEmpty()) {
            return;
        }
        if (!chunk.endsWith("\n")) {
            chunk = chunk + "\n";
        }
        Files.writeString(to, chunk, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }

    private void updateJob(String id, String status, int total, int done, int failed, String current, String message, List<Map<String, Object>> results) {
        jobs.put(id, new Job(id, status, total, done, failed, current, message, List.copyOf(results)));
    }

    private static PerformanceSettings forceEnabled(PerformanceSettings settings) {
        PerformanceSettings base = settings == null ? PerformanceSettings.defaults() : settings;
        if (base.enabled()) {
            return base;
        }
        return new PerformanceSettings(
                true,
                base.tracks(),
                base.warmupIterations(),
                base.measuredIterations(),
                base.forks(),
                base.workloadSize(),
                base.optimizeBudgetMinutes(),
                base.runtime()
        );
    }

    private static Map<String, Object> jobView(Job job) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", job.id());
        body.put("status", job.status());
        body.put("total", job.total());
        body.put("done", job.done());
        body.put("failed", job.failed());
        body.put("currentRunId", job.currentRunId());
        body.put("message", job.message());
        body.put("results", job.results());
        return body;
    }
}
