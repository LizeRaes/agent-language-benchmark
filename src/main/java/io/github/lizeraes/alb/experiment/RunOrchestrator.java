package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.agent.AgentAdapter;
import io.github.lizeraes.alb.agent.AgentExecutionRequest;
import io.github.lizeraes.alb.agent.AgentExecutionResult;
import io.github.lizeraes.alb.agent.AgentRegistry;
import io.github.lizeraes.alb.agent.AgentSettingsStore;
import io.github.lizeraes.alb.analysis.CostEstimator;
import io.github.lizeraes.alb.analysis.ModelPriceBook;
import io.github.lizeraes.alb.artifact.ArtifactStore;
import io.github.lizeraes.alb.catalog.LanguageSkill;
import io.github.lizeraes.alb.catalog.McpServers;
import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.MetricSource;
import io.github.lizeraes.alb.domain.MetricValue;
import io.github.lizeraes.alb.domain.RunStatus;
import io.github.lizeraes.alb.eval.AcceptanceEvaluator;
import io.github.lizeraes.alb.eval.DiffService;
import io.github.lizeraes.alb.eval.InvalidRunClassifier;
import io.github.lizeraes.alb.eval.PerformanceParser;
import io.github.lizeraes.alb.eval.TestTotals;
import io.github.lizeraes.alb.eval.perf.PerformanceMeasureService;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.RunCancelledException;
import io.github.lizeraes.alb.execution.WorkspaceService;
import io.github.lizeraes.alb.persistence.RunRepository;
import io.github.lizeraes.alb.security.SecretRedactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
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
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class RunOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(RunOrchestrator.class);

    private final TaskCatalog catalog;
    private final SkillCatalog skills;
    private final McpServers mcp;
    private final AgentRegistry agents;
    private final WorkspaceService workspaces;
    private final ArtifactStore artifacts;
    private final AcceptanceEvaluator evaluator;
    private final DiffService diffs;
    private final RunRepository repository;
    private final EnvironmentManifest environment;
    private final CostEstimator costEstimator;
    private final AlbProperties properties;
    private final JsonMapper jsonMapper;
    private final LiveProgressService live;
    private final AgentSettingsStore agentSettings;
    private final PerformanceMeasureService performanceMeasure;

    public RunOrchestrator(
            TaskCatalog catalog,
            SkillCatalog skills,
            McpServers mcp,
            AgentRegistry agents,
            WorkspaceService workspaces,
            ArtifactStore artifacts,
            AcceptanceEvaluator evaluator,
            DiffService diffs,
            RunRepository repository,
            EnvironmentManifest environment,
            CostEstimator costEstimator,
            AlbProperties properties,
            JsonMapper jsonMapper,
            LiveProgressService live,
            AgentSettingsStore agentSettings,
            PerformanceMeasureService performanceMeasure
    ) {
        this.catalog = catalog;
        this.skills = skills;
        this.mcp = mcp;
        this.agents = agents;
        this.workspaces = workspaces;
        this.artifacts = artifacts;
        this.evaluator = evaluator;
        this.diffs = diffs;
        this.repository = repository;
        this.environment = environment;
        this.costEstimator = costEstimator;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        this.live = live;
        this.agentSettings = agentSettings;
        this.performanceMeasure = performanceMeasure;
    }

    public Map<String, String> snapshotSettings(io.github.lizeraes.alb.domain.AgentId agent) {
        AgentAdapter adapter = agents.require(agent);
        Map<String, String> settings = new LinkedHashMap<>(adapter.defaultSettings());
        settings.putAll(agentSettings.get(agent.id()));
        Map<String, String> snapshot = new LinkedHashMap<>();
        for (var parameter : adapter.parameters()) {
            String value = settings.get(parameter.id());
            if (value != null) {
                if (SecretRedactor.credentialName(parameter.id()) || !value.equals(SecretRedactor.redact(value))) {
                    throw new IllegalArgumentException("Remove credentials or personal information from agent setting " + parameter.id()
                            + " and use the CLI's authentication configuration");
                }
                snapshot.put(parameter.id(), value);
            }
        }
        return Map.copyOf(snapshot);
    }

    public String createQueuedRun(String experimentId, PlannedAttempt attempt, Duration timeout,
                                  Map<String, String> settings, Map<String, Object> observedEnvironment) {
        String runId = UUID.randomUUID().toString();
        TaskDefinition task = catalog.require(attempt.taskId());
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("schemaVersion", 2);
        config.put("taskId", task.id());
        config.put("taskFamily", task.family());
        config.put("taskVersion", task.version());
        config.put("evaluatorVersion", task.evaluatorVersion());
        config.put("category", task.category().id());
        config.put("language", attempt.language().id());
        config.put("skillId", attempt.skillId());
        config.put("skillState", attempt.skillId() == null ? "disabled" : "recorded");
        config.put("agentSettings", settings);
        config.put("taskFingerprint", RunInputFingerprint.of(task.directory()));
        config.putAll(skillEvidence(attempt));
        config.put("skillName", attempt.skillName());
        if (!attempt.mcpServers().isEmpty()) {
            config.put("mcp", attempt.mcpName());
            config.put("mcpDisplayName", mcpDisplayName(attempt));
            if (attempt.mcpServers().size() == 1) config.put("mcpBinding", attempt.mcpServers().getFirst());
            else config.put("mcpBindings", attempt.mcpServers());
            config.put("mcpFingerprint", mcpFingerprint(attempt));
        }
        config.put("agent", attempt.agent().id());
        var requestedModel = attempt.model().isBlank() ? settings.getOrDefault("model", "") : attempt.model();
        config.put("model", requestedModel);
        config.put("modelState", requestedModel.isBlank() ? "agent_default" : "recorded");
        config.put("toolingProfile", attempt.toolingProfile().id());
        config.put("attemptNumber", attempt.attemptNumber());
        config.put("agentOptimized", attempt.agentOptimized());
        config.put("performanceTrack", attempt.agentOptimized()
                ? PerformanceSettings.AGENT_OPTIMIZED
                : PerformanceSettings.OUT_OF_THE_BOX);
        config.put("timeout", timeout.toString());
        config.put("benchmarkVersion", properties.getVersion());
        config.put("frameworkRevision", observedEnvironment.get("frameworkRevision"));
        PerformanceSettings performance = performanceSettings(experimentId);
        config.put("performance", performance);
        String prompt = SecretRedactor.redact(composePrompt(task, attempt, performance));
        config.put("promptFingerprint", RunInputFingerprint.text(prompt));
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", runId);
        fields.put("experiment_id", experimentId);
        fields.put("task_id", task.id());
        fields.put("task_family", task.family());
        fields.put("task_version", task.version());
        fields.put("category", task.category().id());
        fields.put("language", attempt.language().id());
        fields.put("skill_id", blankToNull(attempt.skillId()));
        fields.put("skill_name", blankToNull(attempt.skillName()));
        fields.put("agent", attempt.agent().id());
        fields.put("model", blankToNull(requestedModel));
        fields.put("tooling_profile", attempt.toolingProfile().id());
        fields.put("attempt_number", attempt.attemptNumber());
        fields.put("run_number", repository.nextRunNumber());
        fields.put("batch_run_number", repository.nextBatchRunNumber(experimentId));
        fields.put("status", RunStatus.QUEUED.id());
        fields.put("created_at", Instant.now().toString());
        fields.put("config_json", jsonMapper.writeValueAsString(config));
        fields.put("environment_json", jsonMapper.writeValueAsString(observedEnvironment));
        fields.put("prompt_text", prompt);
        fields.put("workspace_path", null);
        repository.insertRun(fields);
        live.start(runId, RunStatus.QUEUED.id());
        return runId;
    }

    public void skip(String runId, String reason) {
        if (repository.skipPendingRun(runId, reason)) {
            live.finish(runId, RunStatus.SKIPPED.id(), reason);
        }
    }

    public void execute(String runId, CancellationToken cancellation, Duration timeout) {
        Map<String, Object> run = repository.findRun(runId).orElseThrow();
        PlannedAttempt attempt = new PlannedAttempt(
                String.valueOf(run.get("task_id")),
                io.github.lizeraes.alb.domain.LanguageId.fromId(String.valueOf(run.get("language"))),
                io.github.lizeraes.alb.domain.AgentId.fromId(String.valueOf(run.get("agent"))),
                run.get("model") == null ? "" : String.valueOf(run.get("model")),
                io.github.lizeraes.alb.domain.ToolingProfile.fromId(String.valueOf(run.get("tooling_profile"))),
                ((Number) run.get("attempt_number")).intValue(),
                agentOptimizedFromConfig(String.valueOf(run.get("config_json"))),
                blankToNull(stringOrNull(run.get("skill_id"))),
                blankToNull(stringOrNull(run.get("skill_name")))
        );
        TaskDefinition task = catalog.require(attempt.taskId());
        JsonNode config = jsonMapper.readTree(String.valueOf(run.get("config_json")));
        List<MetricValue> metrics = new ArrayList<>();
        Path agentWorkspace = null;
        try {
            if (cancellation.isTimedOut()) {
                skip(runId, "Batch time budget expired before this run started");
                return;
            }
            if (cancellation.isCancelled()) {
                return;
            }
            if (!repository.prepareQueuedRun(runId)) {
                return;
            }
            live.start(runId, RunStatus.PREPARING.id());
            live.setStatus(runId, RunStatus.PREPARING.id(), "Setting up a fresh workspace");
            List<McpServers.Binding> bindings = new ArrayList<>();
            if (config.path("mcpBindings").isArray()) {
                config.path("mcpBindings").forEach(node -> bindings.add(jsonMapper.treeToValue(node, McpServers.Binding.class)));
            } else if (config.path("mcpBinding").isObject()) {
                bindings.add(jsonMapper.treeToValue(config.path("mcpBinding"), McpServers.Binding.class));
            }
            bindings.forEach(mcp::verifyForRun);
            var selectedSkills = skillsFor(attempt);
            SkillUsage skillUsage = !selectedSkills.isEmpty() && attempt.agent() == io.github.lizeraes.alb.domain.AgentId.CODEX
                    ? new SkillUsage(jsonMapper, selectedSkills.stream().map(LanguageSkill::workspaceDirectory).toList()) : null;
            RunInputFingerprint.verify(config.path("taskFingerprint").asString(""), task.directory());
            String expectedSkills = config.path("skillFingerprint").asString("");
            if (!expectedSkills.isBlank() && !expectedSkills.equals(skillEvidence(attempt).get("skillFingerprint"))) {
                throw new IllegalStateException("Selected skill inputs changed after this run was planned");
            }
            agentWorkspace = workspaces.createAgentWorkspaceWithSkills(runId, task, attempt.language(), selectedSkills);
            if (workspaces.workspaceContainsHiddenTests(agentWorkspace, task, attempt.language())) {
                throw new IllegalStateException("Hidden tests leaked into the agent workspace");
            }
            update(runId, Map.of("workspace_path", "workspaces/" + runId + "/agent"));
            storeText(runId, "prompt", "prompt.md", String.valueOf(run.get("prompt_text")));
            storeText(runId, "config", "config.json", String.valueOf(run.get("config_json")));


            if (cancellation.isTimedOut()) {
                finish(runId, RunStatus.TIMED_OUT, "timeout", "Run reached its time limit", false, null, metrics, null);
                return;
            }
            cancellation.throwIfCancelled();
            AgentAdapter adapter = agents.require(attempt.agent());
            var agentStatus = adapter.probe();
            Map<String, Object> actualEnvironment = new LinkedHashMap<>(environment.capture());
            actualEnvironment.put("agentCliVersion", SecretRedactor.redact(agentStatus.version()));
            actualEnvironment.put("authenticationOptions", SecretRedactor.redact(agentStatus.authMechanism()));
            actualEnvironment.put("environmentFingerprint", RunInputFingerprint.text(jsonMapper.writeValueAsString(actualEnvironment)));
            String environmentJson = jsonMapper.writeValueAsString(actualEnvironment);
            update(runId, Map.of("environment_json", environmentJson));
            storeText(runId, "environment", "environment.json", environmentJson);
            Path stdout = artifacts.resolve(runId, "agent-stdout.log");
            Path stderr = artifacts.resolve(runId, "agent-stderr.log");
            Path events = artifacts.resolve(runId, "agent-events.jsonl");
            AtomicInteger seq = new AtomicInteger();
            live.setStatus(runId, RunStatus.AGENT_RUNNING.id(), "Agent is working");
            update(runId, Map.of("status", RunStatus.AGENT_RUNNING.id()));
            Path workspaceForSample = agentWorkspace;
            Thread sampler = Thread.ofVirtual().start(() -> {
                while (!cancellation.isCancelled() && !Thread.currentThread().isInterrupted()) {
                    try {
                        live.sampleWorkspace(runId, workspaceForSample, diffs);
                        Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    } catch (Exception ignored) {
                        // keep sampling even if one git snapshot fails
                    }
                }
            });
            AgentExecutionResult agentResult;
            try {
                cancellation.throwIfCancelled();
                Map<String, String> settings = new LinkedHashMap<>();
                JsonNode snapshot = config.get("agentSettings");
                if (snapshot != null && snapshot.isObject()) {
                    snapshot.propertyNames().forEach(key -> settings.put(key, snapshot.path(key).asString("")));
                } else {
                    // Historic queued runs did not record their settings. Record the settings actually used.
                    settings.putAll(snapshotSettings(attempt.agent()));
                    actualEnvironment.put("legacyRecoverySettings", settings);
                    String recoveryEnvironment = jsonMapper.writeValueAsString(actualEnvironment);
                    update(runId, Map.of("environment_json", recoveryEnvironment));
                    storeText(runId, "environment", "environment.json", recoveryEnvironment);
                }
                String requestedModel = attempt.model();
                if (requestedModel == null || requestedModel.isBlank()) {
                    requestedModel = settings.getOrDefault("model", "");
                }
                live.markPromptSent(runId);
                update(runId, Map.of("started_at", Instant.now().toString()));
                cancellation.limitDuration(timeout);
                agentResult = adapter.execute(new AgentExecutionRequest(
                        runId,
                        agentWorkspace,
                        stdout,
                        stderr,
                        events,
                        String.valueOf(run.get("prompt_text")),
                        requestedModel,
                        attempt.language(),
                        attempt.toolingProfile(),
                        timeout,
                        line -> {
                            repository.insertEvent(runId, seq.incrementAndGet(), "cli", SecretRedactor.redact(line));
                            live.onEvent(runId, line);
                            if (skillUsage != null) skillUsage.observe(line);
                        },
                        settings,
                        bindings.stream().map(mcp::codexBinding).toList()
                ), cancellation);
            } finally {
                cancellation.clearDurationLimit();
                sampler.interrupt();
                Long activeMillis = live.markAgentFinished(runId);
                if (activeMillis != null) {
                    metrics.add(MetricValue.of("agent.active_ms", activeMillis, "ms", MetricSource.MEASURED));
                }
                if (skillUsage != null) metrics.addAll(skillUsage.metrics());
            }
            update(runId, Map.of("agent_exit_code", agentResult.command().exitCode(),
                    "agent_timed_out", agentResult.command().timedOut() ? 1 : 0));
            live.sampleWorkspace(runId, agentWorkspace, diffs);
            if (agentResult.resolvedModel() != null && !agentResult.resolvedModel().isBlank()) {
                update(runId, Map.of("model_snapshot", agentResult.resolvedModel()));
            }
            metrics.addAll(agentResult.metrics());
            metrics.add(MetricValue.of("agent.turns", agentResult.agentTurns(), "count", MetricSource.DERIVED));
            metrics.add(MetricValue.of("agent.tool_calls", agentResult.toolCalls(), "count", MetricSource.DERIVED));
            metrics.add(MetricValue.of("agent.model_requests", agentResult.modelRequests(), "count", MetricSource.DERIVED));
            persistArtifact(runId, "agent-stdout", stdout, "text/plain");
            persistArtifact(runId, "agent-stderr", stderr, "text/plain");
            persistArtifact(runId, "agent-events", events, "application/json");
            storeText(runId, "agent-command", "agent-command.json", jsonMapper.writeValueAsString(agentResult.commandLine()));

            if (agentResult.command().cancelled() || cancellation.isCancelled()) {
                finish(runId, RunStatus.CANCELLED, "cancelled", "Run cancelled", false, null, metrics, null);
                return;
            }
            if (agentResult.command().timedOut() || cancellation.isTimedOut()) {
                String note = agentResult.command().timedOut() && !cancellation.isTimedOut()
                        ? "Agent reached its time limit" : "Batch reached its time limit";
                finish(runId, RunStatus.TIMED_OUT, "timeout", note, false, null, metrics, agentResult);
                return;
            }

            Object preview = live.snapshot(runId, Map.of("status", RunStatus.AGENT_RUNNING.id())).get("preview");
            String stdoutHead = readHead(stdout);
            String stderrHead = readHead(stderr);
            String eventsHead = readHead(events);
            String previewText = preview == null ? "" : String.valueOf(preview);
            String invalid = InvalidRunClassifier.reason(stdoutHead, stderrHead, eventsHead, previewText);
            if (invalid != null) {
                finish(runId, RunStatus.INVALID, "invalid",
                        withProviderDetail(invalid, stdoutHead, stderrHead, eventsHead, previewText),
                        false, null, metrics, agentResult);
                return;
            }

            DiffService.DiffStats diff = diffs.capture(agentWorkspace);
            metrics.add(MetricValue.of("code.lines_added", diff.linesAdded(), "lines", MetricSource.MEASURED));
            metrics.add(MetricValue.of("code.lines_removed", diff.linesRemoved(), "lines", MetricSource.MEASURED));
            metrics.add(MetricValue.of("code.files_changed", diff.filesChanged(), "files", MetricSource.MEASURED));
            storeText(runId, "diff", "solution.diff", diff.fullDiff());

            live.setStatus(runId, RunStatus.EVALUATING.id(), "Running hidden tests");
            update(runId, Map.of("status", RunStatus.EVALUATING.id()));
            Path evalWorkspace = workspaces.createEvalWorkspace(runId, agentWorkspace, task, attempt.language());
            update(runId, Map.of("eval_workspace_path", "workspaces/" + runId + "/eval"));
            Path testOut = artifacts.resolve(runId, "acceptance-stdout.log");
            Path testErr = artifacts.resolve(runId, "acceptance-stderr.log");
            AcceptanceEvaluator.EvaluationResult evaluation = evaluator.evaluate(
                    task, attempt.language(), evalWorkspace, testOut, testErr, properties.getDefaultTimeout(), cancellation);
            persistArtifact(runId, "acceptance-stdout", testOut, "text/plain");
            persistArtifact(runId, "acceptance-stderr", testErr, "text/plain");
            TestTotals totals = evaluation.totals();
            metrics.add(MetricValue.of("tests.passed", totals.passed(), "count", MetricSource.MEASURED));
            metrics.add(MetricValue.of("tests.failed", totals.failed(), "count", MetricSource.MEASURED));
            metrics.add(MetricValue.of("tests.skipped", totals.skipped(), "count", MetricSource.MEASURED));
            metrics.add(MetricValue.of("tests.total", totals.total(), "count", MetricSource.MEASURED));
            metrics.add(MetricValue.of("tests.pass_rate", totals.passRate(), "percent", MetricSource.DERIVED));
            metrics.add(MetricValue.of("build.success", evaluation.buildSuccess() ? 1 : 0, "bool", MetricSource.MEASURED));

            PerformanceSettings perf = performanceSettings(String.valueOf(run.get("experiment_id")));
            if (perf.enabled() && !cancellation.isStopped()) {
                try {
                    long seed = Math.abs((long) attempt.taskId().hashCode() * 31 + attempt.attemptNumber());
                    metrics.addAll(performanceMeasure.measurePrepared(
                            runId,
                            task,
                            attempt.language(),
                            evalWorkspace,
                            properties.getDefaultTimeout(),
                            cancellation,
                            perf,
                            seed,
                            false
                    ).metrics());
                } catch (Exception e) {
                    log.warn("Performance measurement failed for run {}; keeping acceptance result", runId, e);
                }
            }

            boolean hasProviderCost = metrics.stream().anyMatch(metric -> "cost.provider_reported_usd".equals(metric.name()) && metric.value() != null);
            costEstimator.estimate(metrics, hasProviderCost, !hasProviderCost)
                    .ifPresent(metrics::add);

            if (cancellation.isCancelled()) {
                finish(runId, RunStatus.CANCELLED, "cancelled", "Run cancelled", false, evaluation, metrics, agentResult);
                return;
            }
            if (cancellation.isTimedOut()) {
                finish(runId, RunStatus.TIMED_OUT, "timeout", "Batch reached its time limit", false, evaluation, metrics, agentResult);
                return;
            }
            if (evaluation.infrastructureFailure()) {
                finish(runId, RunStatus.INFRASTRUCTURE_ERROR, "infrastructure", evaluation.error(), false, evaluation, metrics, agentResult);
                return;
            }
            RunStatus status = evaluation.success() ? RunStatus.SUCCEEDED : RunStatus.FAILED;
            String failureCategory = evaluation.success() ? null : (evaluation.buildSuccess() ? "test_failure" : "build_failure");
            String error = evaluation.error();
            if (!evaluation.success() && diff.filesChanged() == 0 && agentResult.command().exitCode() != 0) {
                failureCategory = "agent_error";
                String detail = InvalidRunClassifier.providerMessage(stderrHead, stdoutHead, eventsHead, previewText);
                error = "Agent exited without modifying the workspace (exit " + agentResult.command().exitCode() + ")."
                        + (detail == null ? "" : " " + detail);
            }
            finish(runId, status, failureCategory, error, evaluation.success(), evaluation, metrics, agentResult);
        } catch (RunCancelledException cancelled) {
            finish(runId, RunStatus.CANCELLED, "cancelled", cancelled.getMessage(), false, null, metrics, null);
        } catch (Exception e) {
            log.error("Run {} failed with infrastructure error", runId, e);
            finish(runId, RunStatus.INFRASTRUCTURE_ERROR, "infrastructure", infrastructureMessage(e), false, null, metrics, null);
        }
    }

    public void reevaluate(String runId) throws Exception {
        Map<String, Object> run = repository.findRun(runId).orElseThrow();
        Path workspace = workspaces.existing(runId, "agent");
        if (!Files.isDirectory(workspace)) {
            throw new IllegalStateException("Original workspace is missing");
        }
        TaskDefinition task = catalog.require(String.valueOf(run.get("task_id")));
        var language = io.github.lizeraes.alb.domain.LanguageId.fromId(String.valueOf(run.get("language")));
        Path evalWorkspace = workspaces.createEvalWorkspace(runId + "-reeval", workspace, task, language);
        Path testOut = artifacts.resolve(runId, "acceptance-stdout.log");
        Path testErr = artifacts.resolve(runId, "acceptance-stderr.log");
        CancellationToken token = new CancellationToken();
        AcceptanceEvaluator.EvaluationResult evaluation = evaluator.evaluate(
                task, language, evalWorkspace, testOut, testErr, properties.getDefaultTimeout(), token);
        List<MetricValue> metrics = new ArrayList<>();
        for (Map<String, Object> existing : repository.metricsFor(runId)) {
            if (String.valueOf(existing.get("name")).startsWith("tests.") || String.valueOf(existing.get("name")).startsWith("build.")) {
                continue;
            }
            metrics.add(new MetricValue(
                    String.valueOf(existing.get("name")),
                    existing.get("value") == null ? null : ((Number) existing.get("value")).doubleValue(),
                    existing.get("unit") == null ? null : String.valueOf(existing.get("unit")),
                    MetricSource.fromId(String.valueOf(existing.get("source"))),
                    existing.get("explanation") == null ? null : String.valueOf(existing.get("explanation"))
            ));
        }
        TestTotals totals = evaluation.totals();
        metrics.add(MetricValue.of("tests.passed", totals.passed(), "count", MetricSource.MEASURED));
        metrics.add(MetricValue.of("tests.failed", totals.failed(), "count", MetricSource.MEASURED));
        metrics.add(MetricValue.of("tests.skipped", totals.skipped(), "count", MetricSource.MEASURED));
        metrics.add(MetricValue.of("tests.total", totals.total(), "count", MetricSource.MEASURED));
        metrics.add(MetricValue.of("tests.pass_rate", totals.passRate(), "percent", MetricSource.DERIVED));
        Path perfOut = artifacts.resolve(runId, "performance-stdout.log");
        if (Files.isRegularFile(perfOut) && metrics.stream().noneMatch(metric -> metric.name() != null && metric.name().contains("runtime."))) {
            metrics.addAll(PerformanceParser.parse(perfOut, jsonMapper));
        }
        repository.replaceMetrics(runId, metrics);
        Map<String, Object> fields = new LinkedHashMap<>();
        boolean ok = evaluation.success();
        fields.put("success", ok ? 1 : 0);
        fields.put("tests_passed", totals.passed());
        fields.put("tests_failed", totals.failed());
        fields.put("tests_skipped", totals.skipped());
        fields.put("tests_total", totals.total());
        fields.put("build_success", evaluation.buildSuccess() ? 1 : 0);
        fields.put("status", ok ? RunStatus.SUCCEEDED.id() : RunStatus.FAILED.id());
        fields.put("error", ok ? null : evaluation.error());
        fields.put("failure_kind", ok ? null : "coding");
        fields.put("failure_category", ok ? null : "test_failure");
        update(runId, fields);
        live.finish(runId, ok ? RunStatus.SUCCEEDED.id() : RunStatus.FAILED.id(),
                ok ? "Re-evaluated — tests passed" : "Re-evaluated — tests failed");
    }

    private void finish(
            String runId,
            RunStatus status,
            String failureCategory,
            String error,
            boolean success,
            AcceptanceEvaluator.EvaluationResult evaluation,
            List<MetricValue> metrics,
            AgentExecutionResult agentResult
    ) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("status", status.id());
        fields.put("finished_at", Instant.now().toString());
        fields.put("cancelled", status == RunStatus.CANCELLED ? 1 : 0);
        if (status == RunStatus.INVALID) {
            fields.put("failure_kind", "invalid");
            fields.put("failure_category", failureCategory == null ? "invalid" : failureCategory);
            fields.put("invalid_reason", error);
            fields.put("error", error == null || error.isBlank() ? "Invalid run" : "Invalid run: " + error);
            fields.put("success", null);
        } else {
            fields.put("failure_kind", status == RunStatus.INFRASTRUCTURE_ERROR ? "infrastructure" : (success ? null : "coding"));
            fields.put("failure_category", failureCategory);
            fields.put("error", error);
            fields.put("success", success ? 1 : 0);
        }
        if (evaluation != null) {
            fields.put("tests_passed", evaluation.totals().passed());
            fields.put("tests_failed", evaluation.totals().failed());
            fields.put("tests_skipped", evaluation.totals().skipped());
            fields.put("tests_total", evaluation.totals().total());
            fields.put("build_success", evaluation.buildSuccess() ? 1 : 0);
        }
        if (agentResult != null) {
            fields.put("agent_exit_code", agentResult.command().exitCode());
            fields.put("agent_timed_out", agentResult.command().timedOut() ? 1 : 0);
        }
        attachListPrice(runId, metrics, agentResult);
        update(runId, fields);
        repository.replaceMetrics(runId, metrics);
        String note = LiveProgressService.humanStatus(status.id());
        if (error != null && !error.isBlank()) {
            String one = error.replace('\n', ' ').strip();
            note = note + " — " + (one.length() > 140 ? one.substring(0, 137) + "…" : one);
        }
        live.finish(runId, status.id(), note);
    }

    private void update(String runId, Map<String, Object> fields) {
        repository.updateRun(runId, fields);
    }

    private void storeText(String runId, String kind, String filename, String content) throws Exception {
        ArtifactStore.StoredArtifact stored = artifacts.writeText(runId, filename, content == null ? "" : content);
        persist(runId, kind, stored);
    }

    private void persistArtifact(String runId, String kind, Path path, String mediaType) throws Exception {
        if (path == null || !Files.isRegularFile(path)) {
            return;
        }
        ArtifactStore.StoredArtifact stored = new ArtifactStore.StoredArtifact(path, mediaType, Files.size(path), artifacts.sha256(path));
        persist(runId, kind, stored);
    }

    private void persist(String runId, String kind, ArtifactStore.StoredArtifact stored) {
        repository.upsertArtifact(runId, kind, artifacts.reference(stored.path()), stored.mediaType(), stored.bytes(), stored.sha256());
    }

    String promptFingerprint(TaskDefinition task, PlannedAttempt attempt, PerformanceSettings performance) {
        return RunInputFingerprint.text(SecretRedactor.redact(composePrompt(task, attempt, performance)));
    }

    private String composePrompt(TaskDefinition task, PlannedAttempt attempt, PerformanceSettings performance) {
        String base = """
                You are solving a coding-agent benchmark task.

                Task: %s
                Language: %s
                Category: %s

                %s

                Functional specification:
                %s

                Requirements:
                - Implement the solution in this workspace using idiomatic %s.
                - Keep the existing project layout and public API required by the tests.
                - Do not modify hidden acceptance tests; they are not present in this workspace.
                - Visible tests may be run, but the final evaluation uses an independent hidden suite.
                - Do not access files outside this workspace.
                - When finished, the project must build and the tests must pass.
                """.formatted(
                task.title(),
                SkillLabels.display(attempt.language().id(), attempt.skillId(), attempt.skillName()),
                task.category().displayName(),
                task.prompt() == null ? "" : task.prompt(),
                task.specification() == null ? "" : task.specification(),
                attempt.language().displayName()
        );
        for (var skill : skillsFor(attempt)) {
            String name = skill.invocationName();
            String reference = attempt.agent() == io.github.lizeraes.alb.domain.AgentId.CODEX ? "$" + name : skill.name();
            base += """

                    Language skill:
                    - Use %s for this task. Before changing code, consult the installed instructions at `.agents/skills/%s/SKILL.md` and any relevant references.
                    - Apply the skill within the task's public API and acceptance requirements.
                    """.formatted(reference, skill.workspaceDirectory());
        }
        for (var binding : attempt.mcpServers()) {
            base += """

                    MCP guidance:
                    - Before implementing, consult the configured MCP server "%s" for the applicable skill, rules, or guidance.
                    - Apply relevant guidance while meeting the task specification.
                    """.formatted(binding.codexId());
        }
        if (!attempt.agentOptimized()) {
            return base;
        }
        int minutes = performance == null ? 5 : performance.optimizeBudgetMinutes();
        String language = attempt.language().id();
        String hints = switch (language) {
            case "java" -> "virtual threads, primitive arrays, allocation-aware data layout, and documented HotSpot-friendly patterns. Do not assume Leyden AOT, CDS, GraalVM Native Image, or special JVM flags — those are a separate optimized-runtime track on the same binary.";
            case "python" -> "arrays, multiprocessing or asyncio, and allocation-aware data layout. Do not assume PyPy or a different interpreter — those are a separate optimized-runtime track on the same program.";
            case "typescript" -> "async I/O, worker threads, and V8-friendly data layout. Do not assume a different Node build or packaging tool — those are a separate optimized-runtime track on the same program.";
            default -> "idiomatic performance techniques for this language. Do not assume an alternate runtime; that is a separate track.";
        };
        return base + """

                Agent-optimized track:
                - You have approximately %d minutes of wall time for this attempt.
                - After a correct solution, spend remaining budget making the public API faster and leaner.
                - Stay within ordinary documented %s techniques: %s
                - The harness measures end-to-end wall time and peak RSS from outside the process. In-process microbenchmarks (JMH, pyperf) are optional diagnostics and are not the cross-language score.
                """.formatted(minutes, attempt.language().displayName(), hints);
    }

    private boolean agentOptimizedFromConfig(String configJson) {
        if (configJson == null || configJson.isBlank() || "null".equals(configJson)) {
            return false;
        }
        try {
            return jsonMapper.readTree(configJson).path("agentOptimized").asBoolean(false);
        } catch (Exception e) {
            return false;
        }
    }

    private PerformanceSettings performanceSettings(String experimentId) {
        if (experimentId == null || experimentId.isBlank()) {
            return PerformanceSettings.disabled();
        }
        return repository.findExperiment(experimentId)
                .map(row -> {
                    Object json = row.get("request_json");
                    if (json == null) {
                        return PerformanceSettings.disabled();
                    }
                    try {
                        return PerformanceSettings.fromNode(jsonMapper.readTree(String.valueOf(json)).get("performance"));
                    } catch (Exception e) {
                        return PerformanceSettings.disabled();
                    }
                })
                .orElseGet(PerformanceSettings::disabled);
    }

    private void attachListPrice(String runId, List<MetricValue> metrics, AgentExecutionResult agentResult) {
        Map<String, Object> run = repository.findRun(runId).orElse(Map.of());
        String model = firstNonBlank(
                agentResult == null ? null : agentResult.resolvedModel(),
                run.get("model_snapshot"),
                run.get("model")
        );
        Map<String, Double> metricMap = new LinkedHashMap<>();
        for (MetricValue metric : metrics) {
            if (metric.value() != null) {
                metricMap.put(metric.name(), metric.value());
            }
        }
        String agent = run.get("agent") == null ? null : String.valueOf(run.get("agent"));
        if (!metricMap.containsKey("cost.list_price_cents")) {
            ModelPriceBook.breakdown(model, agent, metricMap).ifPresent(breakdown -> {
                metrics.add(new MetricValue("cost.list_price_cents", breakdown.totalCents(), "cents",
                        MetricSource.ESTIMATED, ModelPriceBook.listPriceExplanation(breakdown)));
                metrics.add(new MetricValue("cost.api_equivalent_usd", breakdown.totalCents() / 100.0, "USD",
                        MetricSource.ESTIMATED, "API list-price equivalent in USD. Distinct from any provider-reported charge."));
                addCost(metrics, "cost.uncached_input_cents", breakdown.uncachedInputCents(), "Uncached input at published input rate.");
                addCost(metrics, "cost.cache_creation_cents", breakdown.cacheCreationCents(), "Cache writes at published cache-write rate.");
                addCost(metrics, "cost.cache_read_cents", breakdown.cacheReadCents(), "Cache reads at published cache-read rate.");
                addCost(metrics, "cost.output_cents", breakdown.outputCents(), "Output at published output rate.");
                addCost(metrics, "cost.reasoning_cents", breakdown.reasoningCents(), "Extra reasoning tokens at published reasoning rate.");
            });
        }
        metrics.add(MetricValue.unavailable(
                "cost.subscription_usd",
                "Actual subscription expenditure is not billed per run and is not estimated here."
        ));
    }

    private static void addCost(List<MetricValue> metrics, String name, Double cents, String explanation) {
        if (cents == null) {
            return;
        }
        metrics.add(new MetricValue(name, cents, "cents", MetricSource.ESTIMATED, explanation));
    }

    private static String infrastructureMessage(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return message;
    }

    private static String firstNonBlank(Object... values) {
        for (Object value : values) {
            if (value == null) {
                continue;
            }
            String text = String.valueOf(value).strip();
            if (!text.isBlank() && !ModelPriceBook.unspecified(text)) {
                return text;
            }
        }
        return null;
    }

    private List<LanguageSkill> skillsFor(PlannedAttempt attempt) {
        if (SkillLabels.isWithout(attempt.skillId())) return List.of();
        return java.util.Arrays.stream(attempt.skillId().split("\\+"))
                .map(id -> skills.require(attempt.language(), id)).toList();
    }

    Map<String, Object> skillEvidence(PlannedAttempt attempt) {
        var selected = skillsFor(attempt);
        if (selected.isEmpty()) return Map.of();
        Map<String, Object> evidence = new LinkedHashMap<>();
        if (selected.size() == 1) {
            LanguageSkill skill = selected.getFirst();
            evidence.put("skillFingerprint", RunInputFingerprint.of(skill.source()));
            evidence.put("skillInvocationName", skill.invocationName());
            evidence.putAll(skill.provenance());
            return evidence;
        }
        var components = selected.stream().map(skill -> {
            Map<String, Object> component = new java.util.TreeMap<>(skill.provenance());
            component.put("id", skill.id());
            component.put("workspaceDirectory", skill.workspaceDirectory());
            component.put("fingerprint", RunInputFingerprint.of(skill.source()));
            return component;
        }).toList();
        evidence.put("skillComponents", components);
        evidence.put("skillFingerprint", RunInputFingerprint.text(jsonMapper.writeValueAsString(components)));
        return evidence;
    }

    String mcpFingerprint(PlannedAttempt attempt) {
        Object bindings = attempt.mcpServers().size() == 1 ? attempt.mcpServers().getFirst() : attempt.mcpServers();
        return RunInputFingerprint.text(jsonMapper.writeValueAsString(bindings));
    }

    String mcpDisplayName(PlannedAttempt attempt) {
        return attempt.mcpServers().stream().map(binding -> mcp.displayName(attempt.language(), binding.name()))
                .collect(java.util.stream.Collectors.joining(" + "));
    }

    private static String stringOrNull(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String withProviderDetail(String reason, String... texts) {
        String detail = InvalidRunClassifier.providerMessage(texts);
        if (detail == null || detail.isBlank() || reason.equalsIgnoreCase(detail)) {
            return reason;
        }
        return reason + ". " + detail;
    }

    private String readHead(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return "";
        }
        try {
            String text = Files.readString(path);
            return text.length() > 20_000 ? text.substring(0, 20_000) : text;
        } catch (Exception e) {
            return "";
        }
    }
}
