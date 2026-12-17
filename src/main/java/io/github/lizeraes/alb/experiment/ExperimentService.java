package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.analysis.SpendEstimator;
import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.domain.AgentId;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

@Service
public class ExperimentService {

    private static final Logger log = LoggerFactory.getLogger(ExperimentService.class);

    private final ExperimentPlanner planner;
    private final RunOrchestrator orchestrator;
    private final RunRepository repository;
    private final JsonMapper jsonMapper;
    private final AlbProperties properties;
    private final TaskCatalog catalog;
    private final SkillCatalog skills;
    private final LiveProgressService live;
    private final SpendEstimator spend;
    private final EnvironmentManifest environment;
    private final TransactionTemplate transactions;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final ConcurrentHashMap<String, CancellationToken> cancellations = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CancellationToken> runControls = new ConcurrentHashMap<>();
    static final String RESTART_INTERRUPT = "Dashboard restarted while this run was in progress. Finished runs and live output were kept.";

    public ExperimentService(
            ExperimentPlanner planner,
            RunOrchestrator orchestrator,
            RunRepository repository,
            JsonMapper jsonMapper,
            AlbProperties properties,
            TaskCatalog catalog,
            SkillCatalog skills,
            LiveProgressService live,
            SpendEstimator spend,
            EnvironmentManifest environment,
            PlatformTransactionManager transactions
    ) {
        this.planner = planner;
        this.orchestrator = orchestrator;
        this.repository = repository;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
        this.catalog = catalog;
        this.skills = skills;
        this.live = live;
        this.spend = spend;
        this.environment = environment;
        this.transactions = new TransactionTemplate(transactions);
    }

    public void recoverAfterRestart() {
        List<Map<String, Object>> inFlight = repository.inFlightRuns();
        if (!inFlight.isEmpty()) {
            repository.interruptInFlight(RESTART_INTERRUPT);
            for (Map<String, Object> run : inFlight) {
                live.finish(String.valueOf(run.get("id")), "infrastructure_error", RESTART_INTERRUPT);
            }
            log.warn("Closed {} in-progress run(s) after restart", inFlight.size());
        }
        for (String experimentId : repository.activeExperimentIds()) {
            resumeOrClose(experimentId);
        }
    }

    private void resumeOrClose(String experimentId) {
        if (cancellations.containsKey(experimentId)) {
            return;
        }
        Map<String, Object> experiment = repository.findExperiment(experimentId).orElse(null);
        if (experiment != null && "paused".equals(String.valueOf(experiment.get("status")))) {
            log.info("Leaving paused batch {} paused across restart", experimentId);
            return;
        }
        List<Map<String, Object>> queued = repository.queuedRuns(experimentId);
        if (queued.isEmpty()) {
            repository.updateExperimentStatus(experimentId, "cancelled", RESTART_INTERRUPT);
            return;
        }
        ExperimentRequest request = experiment == null ? null : parseRequest(experiment.get("request_json"));
        Duration timeout = request != null && request.timeout() != null ? request.timeout() : properties.getDefaultTimeout();
        Duration batchTimeout = request == null ? null : request.batchTimeout();
        int concurrency = experiment == null ? 1 : Math.max(1, ExperimentLabel.intValue(experiment.get("concurrency")));
        CancellationToken token = new CancellationToken();
        cancellations.put(experimentId, token);
        log.info("Resuming batch {} with {} queued run(s)", experimentId, queued.size());
        executor.submit(() -> runExperiment(experimentId, timeout, batchTimeout, concurrency, token));
    }

    public Map<String, Object> preview(ExperimentRequest request) {
        ExperimentPlanner.Plan plan = planner.design(request);
        List<Map<String, Object>> reused = reusableRuns(request);
        Map<AgentId, Map<String, String>> snapshots = snapshots(plan.attempts());
        List<Map<String, Object>> planned = plan.attempts().stream()
                .map(attempt -> plannedContext(attempt, snapshots.get(attempt.agent())))
                .toList();
        List<Map<String, Object>> all = new ArrayList<>(planned);
        reused.forEach(run -> all.add(RunViews.configuration(run, jsonMapper)));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("plannedAttempts", plan.attempts().size());
        response.put("validCombinations", plan.combinations());
        response.put("exclusions", plan.exclusions());
        response.put("excludedOptions", plan.exclusions().values().stream().mapToInt(Integer::intValue).sum());
        response.put("repetitions", request.repetitions());
        response.put("attempts", plan.attempts());
        response.put("reusedRuns", reused.size());
        response.put("context", ExperimentParameters.context(all));
        response.put("concurrency", request.concurrency());
        response.put("estimate", spend.forecast(plan.attempts()));
        response.put("timeout", timeout(request).toString());
        return response;
    }

    Map<String, Object> plannedContext(PlannedAttempt attempt, Map<String, String> settings) {
        var task = catalog.require(attempt.taskId());
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("taskId", task.title());
        values.put("taskFamily", task.family());
        values.put("taskVersion", task.version());
        values.put("language", attempt.language().displayName());
        values.put("agent", attempt.agent().displayName());
        String model = attempt.model().isBlank() ? settings.getOrDefault("model", "") : attempt.model();
        values.put("model", model.isBlank() ? "Agent default" : model);
        values.put("agentSettings", settings);
        values.put("skillId", attempt.skillName() == null ? attempt.skillId() : attempt.skillName());
        values.put("skillState", attempt.skillId() == null ? "disabled" : "recorded");
        values.put("toolingProfile", attempt.toolingProfile().id());
        values.put("mcp", mcpLabel(attempt));
        return values;
    }

    String mcpLabel(PlannedAttempt attempt) {
        return attempt.mcpServers().isEmpty() ? "Without MCP" : orchestrator.mcpDisplayName(attempt);
    }

    private Map<AgentId, Map<String, String>> snapshots(List<PlannedAttempt> attempts) {
        Map<AgentId, Map<String, String>> snapshots = new LinkedHashMap<>();
        attempts.forEach(attempt -> snapshots.computeIfAbsent(attempt.agent(), orchestrator::snapshotSettings));
        return snapshots;
    }

    private List<Map<String, Object>> reusableRuns(ExperimentRequest request) {
        return uniqueIds(request.reusedRunIds()).stream().map(id -> {
            Map<String, Object> row = repository.findRun(id)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown historical run: " + id));
            String status = String.valueOf(row.get("status"));
            if (List.of("queued", "preparing", "agent_running", "evaluating", "paused", "running").contains(status)) {
                throw new IllegalArgumentException("Only finished runs can be reused");
            }
            return row;
        }).toList();
    }

    private Duration timeout(ExperimentRequest request) {
        return request.timeout() == null ? properties.getDefaultTimeout() : request.timeout();
    }

    public String start(ExperimentRequest request) {
        return start(request, null);
    }

    public synchronized String start(ExperimentRequest request, String description) {
        List<PlannedAttempt> attempts = planner.design(request).attempts();
        return startBatch(request, description, attempts, snapshots(attempts), Map.of(), () -> {}, id -> {}, "user_launched");
    }

    synchronized String startPlanned(ExperimentRequest request, String description, List<PlannedAttempt> attempts,
                                     Map<AgentId, Map<String, String>> snapshots, java.util.function.Consumer<String> linkBatch) {
        return startPlanned(request, description, attempts, snapshots, Map.of(), () -> {}, linkBatch);
    }

    synchronized String startPlanned(ExperimentRequest request, String description, List<PlannedAttempt> attempts,
                                     Map<AgentId, Map<String, String>> snapshots, Map<AgentId, String> agentVersions,
                                     Runnable preflight, java.util.function.Consumer<String> linkBatch) {
        return startBatch(request, description, attempts, snapshots, agentVersions, preflight, linkBatch,
                "comparison_completion");
    }

    private String startBatch(ExperimentRequest request, String description, List<PlannedAttempt> attempts,
                              Map<AgentId, Map<String, String>> snapshots, Map<AgentId, String> agentVersions,
                              Runnable preflight, java.util.function.Consumer<String> linkBatch, String origin) {
        List<Map<String, Object>> reused = reusableRuns(request);
        if (attempts.isEmpty() && reused.isEmpty()) {
            throw new IllegalArgumentException("Select at least one valid configuration or a finished run");
        }
        String experimentId = UUID.randomUUID().toString();
        Duration timeout = timeout(request);
        int concurrency = request.concurrency();
        Map<String, Object> observedEnvironment = attempts.isEmpty() ? Map.of() : environment.capture();
        transactions.executeWithoutResult(transaction -> {
            preflight.run();
            int batchNumber = repository.nextBatchNumber();
            repository.insertExperiment(
                    experimentId,
                    ExperimentLabel.name(request, catalog, batchNumber),
                    ExperimentLabel.summary(request, catalog),
                    blankToNull(description),
                    jsonMapper.writeValueAsString(request),
                    attempts.size(),
                    concurrency,
                    batchNumber,
                    origin
            );
            for (Map<String, Object> run : reused) {
                repository.addReusedRun(experimentId, String.valueOf(run.get("id")));
            }
            for (PlannedAttempt attempt : attempts) {
                Map<String, Object> queuedEnvironment = new LinkedHashMap<>(observedEnvironment);
                String agentVersion = agentVersions.get(attempt.agent());
                if (agentVersion != null) queuedEnvironment.put("agentCliVersion", agentVersion);
                orchestrator.createQueuedRun(experimentId, attempt, timeout, snapshots.get(attempt.agent()), queuedEnvironment);
            }
            linkBatch.accept(experimentId);
            repository.updateExperimentStatus(experimentId, attempts.isEmpty() ? "succeeded" : "running", null);
        });
        if (!attempts.isEmpty()) {
            CancellationToken token = new CancellationToken();
            cancellations.put(experimentId, token);
            executor.submit(() -> runExperiment(experimentId, timeout, request.batchTimeout(), concurrency, token));
        }
        return experimentId;
    }

    public synchronized Map<String, Object> stop(String experimentId) {
        String note = "Batch cancelled";
        List<String> pending = transactions.execute(transaction -> {
            if (repository.findExperiment(experimentId).isEmpty()) {
                throw new IllegalArgumentException("Unknown batch");
            }
            List<String> cancelled = repository.cancelPendingBatchRuns(experimentId, note);
            CancellationToken token = cancellations.get(experimentId);
            if (token != null) {
                token.cancel();
            }
            if (token != null || !cancelled.isEmpty() || repository.activeExperimentIds().contains(experimentId)) {
                repository.updateExperimentStatus(experimentId, "cancelled", note);
            }
            return cancelled;
        });
        pending.forEach(runId -> live.finish(runId, "cancelled", note));
        Object status = repository.findExperiment(experimentId).orElseThrow().get("status");
        return Map.of("experimentId", experimentId, "status", status, "cancelledPendingRuns", pending.size());
    }

    public void stopAll() {
        for (String id : repository.activeExperimentIds()) {
            stop(id);
        }
    }

    public synchronized Map<String, Object> pause(String experimentId) {
        if ("cancelled".equals(repository.findExperiment(experimentId).orElseThrow().get("status"))) {
            return Map.of("experimentId", experimentId, "status", "cancelled", "pausedRuns", 0);
        }
        CancellationToken token = cancellations.get(experimentId);
        if (token != null) {
            token.pause();
        }
        int paused = 0;
        for (Map<String, Object> run : repository.listRuns(experimentId, null, null, null, null, null)) {
            String status = String.valueOf(run.get("status"));
            if (List.of("queued", "preparing", "agent_running", "evaluating", "paused").contains(status)) {
                pauseRun(String.valueOf(run.get("id")), false);
                paused++;
            }
        }
        if (token != null || paused > 0) {
            repository.updateExperimentStatus(experimentId, "paused", "Pause requested");
        }
        return Map.of("experimentId", experimentId, "status", "paused", "pausedRuns", paused);
    }

    public synchronized Map<String, Object> resume(String experimentId) {
        if ("cancelled".equals(repository.findExperiment(experimentId).orElseThrow().get("status"))) {
            return Map.of("experimentId", experimentId, "status", "cancelled", "resumedRuns", 0);
        }
        CancellationToken token = cancellations.get(experimentId);
        if (token != null) {
            token.resume();
        }
        int resumed = 0;
        for (Map<String, Object> run : repository.listRuns(experimentId, null, null, null, null, null)) {
            String status = String.valueOf(run.get("status"));
            if (List.of("queued", "preparing", "agent_running", "paused", "evaluating").contains(status)) {
                resumeRun(String.valueOf(run.get("id")), false);
                resumed++;
            }
        }
        if (token != null || resumed > 0) {
            repository.updateExperimentStatus(experimentId, "running", null);
        }
        return Map.of("experimentId", experimentId, "status", "running", "resumedRuns", resumed);
    }

    public Map<String, Object> pauseMany(List<String> batchIds) {
        List<String> ids = uniqueIds(batchIds);
        int n = 0;
        for (String id : ids) {
            pause(id);
            n++;
        }
        return Map.of("paused", n);
    }

    public Map<String, Object> resumeMany(List<String> batchIds) {
        List<String> ids = uniqueIds(batchIds);
        int n = 0;
        for (String id : ids) {
            resume(id);
            n++;
        }
        return Map.of("resumed", n);
    }

    public Map<String, Object> stopRun(String runId) {
        CancellationToken token = runControls.get(runId);
        if (token != null) {
            token.cancel();
        }
        live.setStatus(runId, "cancelled", "Run cancelled");
        Map<String, Object> run = repository.findRun(runId).orElse(Map.of());
        String status = String.valueOf(run.getOrDefault("status", ""));
        if (List.of("queued", "preparing", "agent_running", "paused", "evaluating").contains(status)) {
            repository.updateRun(runId, Map.of(
                    "status", "cancelled",
                    "error", "Run cancelled",
                    "cancelled", 1
            ));
        }
        return Map.of("runId", runId, "status", "cancelled");
    }

    public Map<String, Object> pauseRun(String runId) {
        return pauseRun(runId, true);
    }

    public Map<String, Object> resumeRun(String runId) {
        return resumeRun(runId, true);
    }

    private Map<String, Object> pauseRun(String runId, boolean updateBatch) {
        CancellationToken token = runControls.get(runId);
        if (token != null) {
            token.pause();
        }
        Map<String, Object> run = repository.findRun(runId).orElse(Map.of());
        String previous = String.valueOf(run.getOrDefault("status", "queued"));
        live.setPaused(runId, true, previous);
        if (List.of("preparing", "agent_running", "evaluating").contains(previous)) {
            repository.updateRun(runId, Map.of("status", "paused"));
        }
        if (updateBatch && run.get("experiment_id") != null) {
            maybeMarkBatchPaused(String.valueOf(run.get("experiment_id")));
        }
        return Map.of("runId", runId, "status", "paused");
    }

    private Map<String, Object> resumeRun(String runId, boolean updateBatch) {
        CancellationToken token = runControls.get(runId);
        if (token != null) {
            token.resume();
        }
        Map<String, Object> run = repository.findRun(runId).orElse(Map.of());
        String status = String.valueOf(run.get("status"));
        if (!List.of("queued", "preparing", "agent_running", "evaluating", "paused").contains(status)) {
            return Map.of("runId", runId, "status", status);
        }
        String next = live.pausedFrom(runId);
        if (next == null || next.isBlank() || "paused".equals(next)) {
            next = "queued".equals(String.valueOf(run.get("status"))) ? "queued" : "agent_running";
        }
        live.setPaused(runId, false, next);
        if ("paused".equals(String.valueOf(run.get("status")))) {
            repository.updateRun(runId, Map.of("status", next));
        }
        if (updateBatch && run.get("experiment_id") != null) {
            repository.updateExperimentStatus(String.valueOf(run.get("experiment_id")), "running", null);
        }
        return Map.of("runId", runId, "status", next);
    }

    private void maybeMarkBatchPaused(String experimentId) {
        List<Map<String, Object>> runs = repository.listRuns(experimentId, null, null, null, null, null);
        boolean anyLive = runs.stream().anyMatch(run -> {
            String status = String.valueOf(run.get("status"));
            return List.of("preparing", "agent_running", "evaluating").contains(status);
        });
        if (!anyLive) {
            repository.updateExperimentStatus(experimentId, "paused", "Pause requested");
        }
    }

    private void runExperiment(
            String experimentId,
            Duration timeout,
            Duration batchTimeout,
            int concurrency,
            CancellationToken token
    ) {
        Semaphore semaphore = new Semaphore(concurrency);
        List<Map<String, Object>> queued = repository.queuedRuns(experimentId);
        Instant batchStart = Instant.now();
        Thread watchdog = Thread.ofVirtual().start(() -> watchBatchDeadline(experimentId, batchStart, batchTimeout, token));
        try {
            List<Thread> workers = queued.stream().map(run -> {
                String runId = String.valueOf(run.get("id"));
                CancellationToken runToken = new CancellationToken(token);
                runControls.put(runId, runToken);
                return Thread.ofVirtual().start(() -> {
                    try {
                        semaphore.acquire();
                        waitWhilePaused(runToken);
                        if (token.isCancelled() || runToken.isCancelled()) {
                            return;
                        }
                        if (batchExpired(batchStart, batchTimeout) || token.isTimedOut() || runToken.isTimedOut()) {
                            token.timeout();
                            orchestrator.skip(runId, "Batch time budget expired before this run started");
                            return;
                        }
                        orchestrator.execute(runId, runToken, timeout);
                    } catch (Exception e) {
                        log.error("Experiment {} run failed", experimentId, e);
                    } finally {
                        runControls.remove(runId);
                        semaphore.release();
                    }
                });
            }).toList();
            for (Thread worker : workers) {
                worker.join();
            }
            String status = token.isCancelled() ? "cancelled" : (token.isTimedOut() ? "timed_out" : "succeeded");
            repository.finishExperimentIfNotCancelled(experimentId, status, token.isTimedOut() ? "Batch time budget expired" : null);
        } catch (Exception e) {
            repository.finishExperimentIfNotCancelled(experimentId, "failed", e.getMessage());
        } finally {
            watchdog.interrupt();
            cancellations.remove(experimentId);
        }
    }

    private void watchBatchDeadline(String experimentId, Instant batchStart, Duration batchTimeout, CancellationToken token) {
        if (batchTimeout == null || batchTimeout.isZero() || batchTimeout.isNegative()) {
            return;
        }
        try {
            while (!token.isStopped()) {
                Duration remaining = batchTimeout.minus(Duration.between(batchStart, Instant.now()));
                if (remaining.isZero() || remaining.isNegative()) {
                    token.timeout();
                    log.info("Batch {} hit its time budget", experimentId);
                    return;
                }
                Thread.sleep(Math.min(500, Math.max(50, remaining.toMillis())));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static boolean batchExpired(Instant batchStart, Duration batchTimeout) {
        if (batchTimeout == null || batchTimeout.isZero() || batchTimeout.isNegative()) {
            return false;
        }
        return Instant.now().isAfter(batchStart.plus(batchTimeout));
    }

    private static void waitWhilePaused(CancellationToken token) throws InterruptedException {
        while (token.isPaused() && !token.isStopped()) {
            Thread.sleep(200);
        }
    }

    private static String str(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        return text.isBlank() || "null".equals(text) ? null : text;
    }

    public Map<String, Object> createGroup(String name, String description, List<String> runIds) {
        return createGroup(name, description, runIds, List.of());
    }

    public Map<String, Object> createGroup(String name, String description, List<String> runIds, List<String> batchIds) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Comparison name is required");
        }
        String comparisonId = UUID.randomUUID().toString();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("name", name.strip());
        request.put("description", blankToNull(description));
        request.put("manual", true);
        repository.insertComparison(
                comparisonId,
                null,
                name.strip(),
                blankToNull(description),
                "Selected runs",
                jsonMapper.writeValueAsString(request)
        );
        addMembers(comparisonId, runIds, batchIds);
        return getComparison(comparisonId);
    }

    public Map<String, Object> rename(String id, String name, String description) {
        Map<String, Object> existing = repository.findComparison(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown comparison"));
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Comparison name is required");
        }
        String resolvedName = name.strip();
        repository.updateComparisonMeta(id, resolvedName, blankToNull(description));
        Object batchId = existing.get("batch_id");
        if (batchId != null && !blank(batchId)) {
            repository.updateExperimentMeta(String.valueOf(batchId), resolvedName, blankToNull(description));
        }
        return getComparison(id);
    }

    public Map<String, Object> addRuns(String id, List<String> runIds) {
        return addRuns(id, runIds, List.of());
    }

    public Map<String, Object> addRuns(String id, List<String> runIds, List<String> batchIds) {
        repository.findComparison(id).orElseThrow(() -> new IllegalArgumentException("Unknown comparison"));
        List<String> ids = uniqueIds(runIds);
        List<String> batches = uniqueIds(batchIds);
        if (ids.isEmpty() && batches.isEmpty()) {
            throw new IllegalArgumentException("Select at least one run or batch");
        }
        addMembers(id, ids, batches);
        return getComparison(id);
    }

    private void addMembers(String comparisonId, List<String> runIds, List<String> batchIds) {
        List<String> ids = uniqueIds(runIds);
        if (!ids.isEmpty()) {
            repository.addRunsToComparison(comparisonId, ids);
        }
        for (String batchId : uniqueIds(batchIds)) {
            repository.findExperiment(batchId).orElseThrow(() -> new IllegalArgumentException("Unknown batch"));
            repository.addExperimentRunsToComparison(comparisonId, batchId);
        }
    }

    private static List<String> uniqueIds(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String id : ids) {
            if (id != null && !id.isBlank()) {
                unique.add(id.strip());
            }
        }
        return List.copyOf(unique);
    }

    public void archiveRuns(List<String> runIds, String comment) {
        List<String> ids = runIds == null ? List.of() : runIds.stream().filter(value -> value != null && !value.isBlank()).toList();
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("Select at least one run");
        }
        List<String> experiments = new ArrayList<>();
        for (String runId : ids) {
            repository.findRun(runId).ifPresent(run -> {
                Object experimentId = run.get("experiment_id");
                if (experimentId != null) {
                    experiments.add(String.valueOf(experimentId));
                }
            });
        }
        repository.archiveRuns(ids, comment == null || comment.isBlank() ? null : comment.strip());
        experiments.stream().distinct().forEach(repository::recountExperiment);
    }

    public void unarchive(String runId) {
        Map<String, Object> run = repository.findRun(runId).orElseThrow(() -> new IllegalArgumentException("Unknown run"));
        repository.unarchiveRun(runId);
        if (run.get("experiment_id") != null) {
            repository.recountExperiment(String.valueOf(run.get("experiment_id")));
        }
    }

    public List<Map<String, Object>> list() {
        Map<String, SpendEstimator.BatchSpend> spendByBatch = spend.byExperiment();
        return repository.listExperiments().stream().map(row -> {
            Map<String, Object> body = describe(row);
            SpendEstimator.attach(body, spendByBatch.get(String.valueOf(row.get("id"))));
            return body;
        }).toList();
    }

    public List<Map<String, Object>> listComparisons() {
        return listComparisons(false);
    }

    public List<Map<String, Object>> listComparisons(boolean includeArchived) {
        return repository.listComparisons(includeArchived).stream().map(this::describe).toList();
    }

    public Map<String, Object> updateComparisonPreferences(String id, Boolean favorite, Boolean archived) {
        if (favorite == null && archived == null) {
            throw new IllegalArgumentException("Set favorite or archived");
        }
        if (!repository.updateComparisonPreferences(id, favorite, archived)) {
            throw new IllegalArgumentException("Unknown comparison");
        }
        return getComparison(id);
    }

    public Map<String, Object> get(String id) {
        Map<String, Object> row = repository.findExperiment(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown batch"));
        Map<String, Object> body = describe(row);
        SpendEstimator.attach(body, spend.forExperiment(id));
        List<Map<String, Object>> owned = repository.listRuns(id, null, null, null, null, null);
        List<Map<String, Object>> reused = repository.reusedRuns(id);
        List<Map<String, Object>> selected = new ArrayList<>(owned);
        selected.addAll(reused);
        body.put("runs", decorateRuns(owned));
        body.put("reusedRuns", decorateRuns(reused));
        body.put("context", ExperimentParameters.context(selected.stream()
                .map(run -> RunViews.configuration(run, jsonMapper)).toList()));
        body.put("provenanceVariation", RunViews.provenanceVariation(selected, jsonMapper));
        return body;
    }

    public Map<String, Object> getComparison(String id) {
        Map<String, Object> row = repository.findComparison(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown comparison"));
        Map<String, Object> body = describe(row);
        body.put("runs", decorateRuns(repository.listRuns(null, null, null, null, null, null, false, id)));
        return body;
    }

    public Map<String, Object> describe(Map<String, Object> row) {
        Map<String, Object> body = new LinkedHashMap<>(row);
        if (row.containsKey("favorite")) {
            body.put("favorite", ExperimentLabel.intValue(row.get("favorite")) != 0);
            body.put("archived", ExperimentLabel.intValue(row.get("archived")) != 0);
        }
        ExperimentRequest request = parseRequest(row.get("request_json"));
        Map<String, Object> matrix = ExperimentLabel.matrix(request, catalog, skills);
        int batchNumber = ExperimentLabel.intValue(row.get("batch_number"));
        String batchLabel = ExperimentLabel.batchName(batchNumber);
        String summary = blank(row.get("summary")) ? ExperimentLabel.summary(request, catalog) : String.valueOf(row.get("summary"));
        String storedName = blank(row.get("name")) ? null : String.valueOf(row.get("name"));
        String name = storedName != null ? storedName : (batchNumber > 0 ? batchLabel : "Comparison");
        body.put("batchNumber", batchNumber > 0 ? batchNumber : null);
        body.put("batchLabel", batchNumber > 0 ? batchLabel : null);
        body.put("batchId", row.get("batch_id") != null ? row.get("batch_id") : (batchNumber > 0 ? row.get("id") : null));
        body.put("name", name);
        body.put("summary", summary);
        body.put("description", blank(row.get("description")) ? null : String.valueOf(row.get("description")));
        body.put("matrix", matrix);
        if (request != null) {
            body.put("researchQuestion", request.researchQuestion());
            body.put("hypothesis", request.hypothesis());
        }
        return body;
    }

    private ExperimentRequest parseRequest(Object json) {
        if (json == null) {
            return null;
        }
        try {
            JsonNode node = jsonMapper.readTree(String.valueOf(json));
            String timeoutText = node.path("timeout").asString("");
            Duration timeout = timeoutText.isBlank() ? null : Duration.parse(timeoutText);
            String batchTimeoutText = node.path("batchTimeout").asString("");
            Duration batchTimeout = batchTimeoutText.isBlank() ? null : Duration.parse(batchTimeoutText);
            return new ExperimentRequest(
                    stringList(node.get("taskIds")),
                    stringList(node.get("languages")),
                    stringList(node.get("agents")),
                    stringList(node.get("models")),
                    stringList(node.get("toolingProfiles")),
                    node.path("repetitions").asInt(1),
                    node.path("concurrency").asInt(1),
                    timeout,
                    node.path("costBudgetUsd").isNumber() ? node.path("costBudgetUsd").asDouble() : null,
                    node.path("runAll").asBoolean(false),
                    node.path("name").isString() ? node.path("name").asString() : null,
                    PerformanceSettings.fromNode(node.get("performance")),
                    batchTimeout,
                    stringListMap(node.get("languageSkills")),
                    stringListMap(node.get("agentModels")),
                    stringList(node.get("reusedRunIds")),
                    node.path("researchQuestion").asString(null),
                    node.path("hypothesis").asString(null),
                    node.path("reuseOnly").asBoolean(false),
                    stringListMap(node.get("languageMcp")),
                    node.path("factorialSkills").asBoolean(false), node.path("factorialMcp").asBoolean(false)
            );
        } catch (Exception e) {
            return null;
        }
    }

    private List<Map<String, Object>> decorateRuns(List<Map<String, Object>> runs) {
        List<Map<String, Object>> decorated = new ArrayList<>();
        for (Map<String, Object> run : runs) {
            decorated.add(RunViews.decorate(new LinkedHashMap<>(run)));
        }
        return decorated;
    }

    private Map<String, List<String>> stringListMap(JsonNode node) {
        Map<String, List<String>> values = new LinkedHashMap<>();
        if (node == null || !node.isObject()) {
            return values;
        }
        node.propertyNames().forEach(name -> values.put(name, stringList(node.get(name))));
        return values;
    }

    private List<String> stringList(JsonNode node) {
        List<String> values = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return values;
        }
        for (JsonNode item : node) {
            if (item.isString()) {
                values.add(item.asString());
            }
        }
        return values;
    }

    private boolean blank(Object value) {
        return value == null || String.valueOf(value).isBlank() || "null".equals(String.valueOf(value));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
