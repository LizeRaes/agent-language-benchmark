package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.analysis.SpendEstimator;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.catalog.ToolingSettings;
import io.github.lizeraes.alb.experiment.ExperimentLabel;
import io.github.lizeraes.alb.experiment.LiveProgressService;
import io.github.lizeraes.alb.experiment.RunViews;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/live")
public class LiveController {

    private static final List<String> ACTIVE = List.of("queued", "preparing", "agent_running", "paused", "evaluating");

    private final RunRepository repository;
    private final LiveProgressService live;
    private final TaskCatalog catalog;
    private final SpendEstimator spend;
    private final ToolingSettings tooling;
    private final JsonMapper json;

    public LiveController(RunRepository repository, LiveProgressService live, TaskCatalog catalog, SpendEstimator spend,
                          ToolingSettings tooling, JsonMapper json) {
        this.repository = repository;
        this.live = live;
        this.catalog = catalog;
        this.spend = spend;
        this.tooling = tooling;
        this.json = json;
    }

    @GetMapping
    public Map<String, Object> live(
            @RequestParam(required = false) String experimentId,
            @RequestParam(required = false) String batchId,
            @RequestParam(required = false) String comparisonId
    ) {
        String launchId = firstNonBlank(batchId, experimentId);
        boolean scoped = launchId != null || (comparisonId != null && !comparisonId.isBlank());
        List<Map<String, Object>> runs = repository.listRuns(launchId, null, null, null, null, null, scoped, comparisonId);
        Map<String, Map<String, Object>> spendRows = new LinkedHashMap<>();
        for (Map<String, Object> row : repository.spendInputs(launchId)) {
            spendRows.put(String.valueOf(row.get("run_id")), row);
        }
        Instant cutoff = Instant.now().minusSeconds(30 * 60);
        List<Map<String, Object>> cards = new ArrayList<>();
        var toolingOptions = tooling.options();
        int active = 0;
        int stale = 0;
        for (Map<String, Object> run : runs) {
            String status = String.valueOf(run.get("status"));
            boolean isActive = ACTIVE.contains(status);
            Instant finished = parse(run.get("finished_at"));
            Instant created = parse(run.get("created_at"));
            if (!scoped) {
                if (!isActive && (finished == null || finished.isBefore(cutoff))) {
                    continue;
                }
                if ("queued".equals(status) && created != null && created.isBefore(cutoff)) {
                    continue;
                }
            }
            Map<String, Object> card = new LinkedHashMap<>();
            String taskId = String.valueOf(run.get("task_id"));
            card.put("id", run.get("id"));
            card.put("runNumber", run.get("run_number"));
            card.put("batchNumber", run.get("batch_number"));
            card.put("batchRunNumber", run.get("batch_run_number"));
            card.put("runLabel", ExperimentLabel.runLabel(
                    run.get("batch_number"),
                    run.get("batch_run_number"),
                    run.get("run_number"),
                    String.valueOf(run.get("id"))
            ));
            card.put("taskId", taskId);
            card.put("taskTitle", catalog.find(taskId).map(task -> task.title()).orElse(taskId));
            card.put("language", run.get("language"));
            card.put("skillId", run.get("skill_id"));
            card.put("skillName", run.get("skill_name"));
            card.put("languageLabel", RunViews.languageLabel(run));
            String language = String.valueOf(run.get("language"));
            card.put("baseLanguageLabel", SkillLabels.languageName(language));
            var configuration = RunViews.configuration(run, json);
            card.put("skillState", configuration.get("skillState"));
            if (configuration.get("mcp") instanceof String mcp && !mcp.isBlank()) {
                Object label = configuration.get("mcpDisplayName");
                if (!(label instanceof String name) || name.isBlank()) {
                    var options = toolingOptions.get(language);
                    label = options == null ? mcp : options.mcpServers().stream()
                            .filter(server -> mcp.equals(server.name()) && server.displayName() != null)
                            .map(ToolingSettings.ServerOption::displayName).findFirst().orElse(mcp);
                }
                card.put("mcpName", label);
            }
            if ("java".equals(language)) {
                card.put("jdkVersion", RunViews.jdkVersion(run, json));
            }
            card.put("createdAt", run.get("created_at"));
            card.put("finishedAt", run.get("finished_at"));
            card.put("active", isActive);
            card.put("experimentId", run.get("experiment_id"));
            card.put("agent", run.get("agent"));
            card.put("attempt", run.get("attempt_number"));
            card.put("error", run.get("error"));
            Map<String, Object> spendRow = spendRows.get(String.valueOf(run.get("id")));
            if (spendRow != null) {
                run.put("live_input_tokens", spendRow.get("input_tokens"));
                run.put("live_output_tokens", spendRow.get("output_tokens"));
                run.put("live_cached_tokens", spendRow.get("cached_tokens"));
                if (spendRow.get("model") != null) {
                    run.put("model_snapshot", spendRow.get("model"));
                }
            }
            spend.resolveModel(run);
            card.putAll(live.snapshot(String.valueOf(run.get("id")), run));
            if (isActive) {
                active++;
            }
            if ("stale".equals(card.get("tokenHealth"))
                    || "stale".equals(card.get("codeHealth"))
                    || "stale".equals(card.get("streamHealth"))) {
                stale++;
            }
            cards.add(card);
        }
        List<Optional<Double>> estimates = new ArrayList<>();
        for (Map<String, Object> card : cards) {
            Object value = card.get("estimatedCostUsd");
            estimates.add(value instanceof Number number
                    ? Optional.of(number.doubleValue())
                    : Optional.empty());
        }
        SpendEstimator.BatchSpend spend = SpendEstimator.fromRunEstimates(estimates);
        cards.sort((a, b) -> {
            if (scoped) {
                int aN = asInt(a.get("batchRunNumber"));
                int bN = asInt(b.get("batchRunNumber"));
                if (aN > 0 && bN > 0 && aN != bN) {
                    return Integer.compare(aN, bN);
                }
            }
            return String.valueOf(a.get("createdAt")).compareTo(String.valueOf(b.get("createdAt")));
        });
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("polledAt", Instant.now().toString());
        body.put("experimentId", launchId);
        body.put("batchId", launchId);
        body.put("scoped", scoped);
        int completed = 0;
        for (Map<String, Object> card : cards) {
            if (terminal(String.valueOf(card.get("status")))) {
                completed++;
            }
        }
        body.put("activeCount", active);
        body.put("staleCount", stale);
        body.put("completedCount", completed);
        body.put("totalCount", cards.size());
        if (scoped && launchId != null) {
            SpendEstimator.attach(body, this.spend.forExperiment(launchId));
        } else {
            SpendEstimator.attach(body, spend);
        }
        body.put("runs", cards);
        return body;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private Instant parse(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(String.valueOf(value));
        } catch (Exception e) {
            return Instant.EPOCH;
        }
    }

    private static int asInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean terminal(String status) {
        return "succeeded".equals(status)
                || "failed".equals(status)
                || "cancelled".equals(status)
                || "timed_out".equals(status)
                || "infrastructure_error".equals(status)
                || "invalid".equals(status)
                || "skipped".equals(status);
    }
}
