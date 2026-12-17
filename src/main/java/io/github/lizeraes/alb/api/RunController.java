package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.api.dto.RunGroupRequest;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.artifact.ArtifactStore;
import io.github.lizeraes.alb.security.SecretRedactor;
import java.nio.charset.StandardCharsets;
import io.github.lizeraes.alb.experiment.CodexToolActivity;
import io.github.lizeraes.alb.experiment.ExperimentLabel;
import io.github.lizeraes.alb.experiment.ExperimentService;
import io.github.lizeraes.alb.experiment.LiveProgressService;
import io.github.lizeraes.alb.experiment.RunViews;
import io.github.lizeraes.alb.analysis.TokenTelemetryReprocessor;
import io.github.lizeraes.alb.analysis.SpendEstimator;
import io.github.lizeraes.alb.experiment.RunOrchestrator;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/runs")
public class RunController {

    private final RunRepository repository;
    private final RunOrchestrator orchestrator;
    private final LiveProgressService live;
    private final TaskCatalog catalog;
    private final ArtifactStore artifacts;
    private final ExperimentService experiments;
    private final TokenTelemetryReprocessor tokenReprocessor;
    private final JsonMapper jsonMapper;
    private final SpendEstimator spend;

    public RunController(
            RunRepository repository,
            RunOrchestrator orchestrator,
            LiveProgressService live,
            TaskCatalog catalog,
            ArtifactStore artifacts,
            ExperimentService experiments,
            TokenTelemetryReprocessor tokenReprocessor,
            JsonMapper jsonMapper,
            SpendEstimator spend
    ) {
        this.repository = repository;
        this.orchestrator = orchestrator;
        this.live = live;
        this.catalog = catalog;
        this.artifacts = artifacts;
        this.experiments = experiments;
        this.tokenReprocessor = tokenReprocessor;
        this.jsonMapper = jsonMapper;
        this.spend = spend;
    }

    @GetMapping
    public List<Map<String, Object>> list(
            @RequestParam(required = false) String experimentId,
            @RequestParam(required = false) String taskId,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String agent,
            @RequestParam(required = false) String model,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String comparisonId,
            @RequestParam(defaultValue = "false") boolean includeArchived
    ) {
        return repository.listRuns(experimentId, taskId, language, agent, model, category, includeArchived, comparisonId)
                .stream()
                .map(this::decorate)
                .toList();
    }

    @GetMapping("/{id}")
    public Map<String, Object> one(@PathVariable String id) {
        Map<String, Object> run = repository.findRun(id).orElseThrow(() -> new IllegalArgumentException("Unknown run"));
        Map<String, Object> body = decorate(new LinkedHashMap<>(run));
        List<Map<String, Object>> events = repository.eventsFor(id);
        List<String> payloads = new ArrayList<>();
        List<Map<String, Object>> timeline = new ArrayList<>();
        var toolActivity = "codex".equals(run.get("agent")) ? new CodexToolActivity(jsonMapper) : null;
        for (Map<String, Object> event : events) {
            Map<String, Object> row = new LinkedHashMap<>(event);
            String payload = event.get("payload_json") == null ? "" : String.valueOf(event.get("payload_json"));
            payloads.add(payload);
            boolean tool = toolActivity != null && toolActivity.observe(((Number) event.get("seq")).longValue(), payload);
            row.put("readable", tool ? null : live.extractReadable(payload));
            timeline.add(row);
        }
        if (toolActivity != null) {
            var calls = toolActivity.bySequence();
            for (var row : timeline) {
                var call = calls.get(((Number) row.get("seq")).longValue());
                if (call != null) {
                    row.put("toolActivity", call);
                    row.put("readable", live.extractReadable(String.valueOf(row.get("payload_json"))));
                }
            }
        }
        Map<String, Object> configuration = RunViews.configuration(run, jsonMapper);
        body.put("inputParameters", RunViews.inputParameters(configuration));
        body.put("executionProvenance", RunViews.provenance(run, configuration, jsonMapper));
        body.put("metrics", repository.metricsFor(id));
        body.put("events", events);
        body.put("timeline", timeline);
        body.put("finalMessage", live.extractFinalMessage(payloads));
        body.put("artifacts", RunViews.artifacts(repository.artifactsFor(id)));
        var progress = live.snapshot(id, run);
        body.put("live", progress);
        body.put("spendEstimate", spend.ledger().run(id, progress));
        return body;
    }

    @PostMapping("/archive")
    public Map<String, Object> archive(@RequestBody RunGroupRequest dto) {
        experiments.archiveRuns(dto.runIds(), dto.comment());
        return Map.of("status", "archived", "count", dto.runIds() == null ? 0 : dto.runIds().size());
    }

    @PostMapping("/{id}/archive")
    public Map<String, Object> archiveOne(@PathVariable String id, @RequestBody(required = false) RunGroupRequest dto) {
        experiments.archiveRuns(List.of(id), dto == null ? null : dto.comment());
        return one(id);
    }

    @PostMapping("/{id}/unarchive")
    public Map<String, Object> unarchive(@PathVariable String id) {
        experiments.unarchive(id);
        return one(id);
    }

    @PostMapping("/{id}/reevaluate")
    public Map<String, Object> reevaluate(@PathVariable String id) throws Exception {
        orchestrator.reevaluate(id);
        return one(id);
    }

    @PostMapping("/reprocess-tokens")
    public Map<String, Object> reprocessTokens() {
        return tokenReprocessor.reprocessAll();
    }

    @PostMapping("/{id}/stop")
    public Map<String, Object> stop(@PathVariable String id) {
        return experiments.stopRun(id);
    }

    @PostMapping("/{id}/pause")
    public Map<String, Object> pause(@PathVariable String id) {
        return experiments.pauseRun(id);
    }

    @PostMapping("/{id}/resume")
    public Map<String, Object> resume(@PathVariable String id) {
        return experiments.resumeRun(id);
    }

    @GetMapping("/{id}/artifacts/{kind}")
    public ResponseEntity<byte[]> artifact(@PathVariable String id, @PathVariable String kind) throws Exception {
        Map<String, Object> match = repository.artifactsFor(id).stream()
                .filter(row -> kind.equals(String.valueOf(row.get("kind"))))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown artifact"));
        Path path = artifacts.storedPath(id, String.valueOf(match.get("path")));
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("Artifact file is missing");
        }
        String media = match.get("media_type") == null ? "text/plain" : String.valueOf(match.get("media_type"));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + path.getFileName() + "\"")
                .contentType(MediaType.parseMediaType(media))
                .body(SecretRedactor.redact(Files.readString(path)).getBytes(StandardCharsets.UTF_8));
    }

    private Map<String, Object> decorate(Map<String, Object> run) {
        String taskId = String.valueOf(run.get("task_id"));
        run.put("taskTitle", catalog.find(taskId).map(task -> task.title()).orElse(taskId));
        RunViews.decorate(run);
        run.put("runNumber", run.get("run_number"));
        run.put("batchNumber", run.get("batch_number"));
        run.put("batchRunNumber", run.get("batch_run_number"));
        run.put("runLabel", ExperimentLabel.runLabel(
                run.get("batch_number"),
                run.get("batch_run_number"),
                run.get("run_number"),
                String.valueOf(run.get("id"))
        ));
        Object snapshot = run.get("model_snapshot");
        if (snapshot != null && !String.valueOf(snapshot).isBlank()) {
            run.put("modelSnapshot", snapshot);
        }
        if (run.get("archived") instanceof Number number) {
            run.put("archived", number.intValue() != 0);
        }
        return run;
    }
}
