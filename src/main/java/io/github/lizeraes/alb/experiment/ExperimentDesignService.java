package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.core.type.TypeReference;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class ExperimentDesignService {

    private static final Set<String> ACTIVE = Set.of("queued", "preparing", "agent_running", "evaluating", "paused", "running");

    private final RunRepository runs;
    private final ExperimentPlanner planner;
    private final ExperimentService experiments;
    private final RunOrchestrator orchestrator;
    private final TaskCatalog tasks;
    private final SkillCatalog skills;
    private final JsonMapper json;
    private final TransactionTemplate transactions;

    public ExperimentDesignService(RunRepository runs, ExperimentPlanner planner, ExperimentService experiments,
                                   RunOrchestrator orchestrator, TaskCatalog tasks, SkillCatalog skills,
                                   JsonMapper json, PlatformTransactionManager transactions) {
        this.runs = runs;
        this.planner = planner;
        this.experiments = experiments;
        this.orchestrator = orchestrator;
        this.tasks = tasks;
        this.skills = skills;
        this.json = json;
        this.transactions = new TransactionTemplate(transactions);
    }

    public record Selection(String name, String description, String researchQuestion, String hypothesis, String mode,
                            boolean finishedOnly, boolean includeUnverified, List<String> runIds, List<String> batchIds,
                            List<String> followUpBatchIds, ExperimentRequest matrix) {
        public Selection {
            runIds = distinct(runIds);
            batchIds = distinct(batchIds);
            followUpBatchIds = distinct(followUpBatchIds);
            mode = "coverage".equals(mode) ? "coverage" : "runs";
        }

        Selection withFollowUps(List<String> batches) {
            return new Selection(name, description, researchQuestion, hypothesis, mode, finishedOnly, includeUnverified,
                    runIds, batchIds, batches, matrix);
        }
    }

    public record Design(String id, Selection selection) {}

    public record CoverageRow(String id, String taskId, String task, String language, String agent, String model,
                              String skill, String tooling, int finished, int successful, int inProgress,
                              int unverified, int missing, List<String> finishedRunIds, List<String> inProgressRunIds,
                              List<String> unverifiedRunIds) {}

    public record Coverage(List<CoverageRow> rows, int target, Map<String, Integer> exclusions,
                           Map<String, Object> context) {}

    record Combination(String id, PlannedAttempt attempt, Map<String, Object> parameters) {}

    record Matrix(List<Combination> combinations, Map<AgentId, Map<String, String>> snapshots,
                          Map<String, Integer> exclusions) {}

    private record RecordedRun(String id, String status, boolean success, Map<String, Object> parameters) {}

    public Design load(String id) {
        Map<String, Object> row = requireComparison(id);
        tools.jackson.databind.JsonNode document;
        try {
            document = json.readTree(String.valueOf(row.get("request_json")));
        } catch (Exception malformedLegacyRequest) {
            document = null;
        }
        var node = document == null ? null : document.path("design");
        if (node != null && node.isObject()) {
            Selection saved = json.treeToValue(node, Selection.class);
            // The comparison can be renamed independently by the comparisons page.
            Set<String> explicitRuns = new LinkedHashSet<>(saved.runIds());
            Set<String> suggested = new LinkedHashSet<>(resolvedMembers(document));
            runs.comparisonMembers(id).stream().filter(member -> !suggested.contains(member)).forEach(explicitRuns::add);
            return new Design(id, new Selection((String) row.get("name"), (String) row.get("description"),
                    saved.researchQuestion(), saved.hypothesis(), saved.mode(), saved.finishedOnly(), saved.includeUnverified(),
                    List.copyOf(explicitRuns), saved.batchIds(), saved.followUpBatchIds(), saved.matrix()));
        }
        return new Design(id, new Selection((String) row.get("name"), (String) row.get("description"),
                null, null, "runs", true, false, runs.comparisonMembers(id), List.of(), List.of(), null));
    }

    private List<String> resolvedMembers(tools.jackson.databind.JsonNode document) {
        List<String> ids = new ArrayList<>();
        document.path("resolvedRunIds").forEach(item -> ids.add(item.asString()));
        return ids;
    }

    public synchronized Design save(String id, Selection draft) {
        if (draft.name() == null || draft.name().isBlank()) {
            throw new IllegalArgumentException("Enter an experiment title");
        }
        String resolved = id == null ? UUID.randomUUID().toString() : id;
        transactions.executeWithoutResult(transaction -> {
            Selection saved = draft.withFollowUps(id == null ? List.of() : load(id).selection().followUpBatchIds());
            List<String> members = members(saved);
            String document = document(saved, members);
            if (id == null) {
                runs.insertComparison(resolved, null, draft.name().strip(), draft.description(), "Designed experiment", document);
            } else {
                runs.updateExperimentDesign(resolved, draft.name().strip(), draft.description(), document);
            }
            runs.replaceComparisonMembers(resolved, members);
        });
        return load(resolved);
    }

    private String document(Selection selection, List<String> members) {
        return json.writeValueAsString(Map.of("design", selection, "resolvedRunIds", members));
    }

    private List<String> members(Selection selection) {
        Set<String> members = new LinkedHashSet<>();
        if ("coverage".equals(selection.mode()) && hasSelections(selection.matrix())) {
            Coverage coverage = coverage(selection.matrix());
            for (CoverageRow row : coverage.rows()) {
                members.addAll(row.finishedRunIds());
                if (!selection.finishedOnly()) {
                    members.addAll(row.inProgressRunIds());
                }
                if (selection.includeUnverified()) {
                    members.addAll(row.unverifiedRunIds());
                }
            }
        }
        if ("runs".equals(selection.mode())) {
            for (String id : selection.runIds()) {
                runs.findRun(id).orElseThrow(() -> new IllegalArgumentException("An included run no longer exists"));
                members.add(id);
            }
        }
        List<String> batches = new ArrayList<>(selection.followUpBatchIds());
        if ("runs".equals(selection.mode())) {
            batches.addAll(selection.batchIds());
        }
        for (String batch : batches) {
            runs.findExperiment(batch).orElseThrow(() -> new IllegalArgumentException("An included batch no longer exists"));
            runs.listRuns(batch, null, null, null, null, null, false, null, true)
                    .forEach(run -> members.add((String) run.get("id")));
        }
        return List.copyOf(members);
    }

    public Coverage coverage(ExperimentRequest request) {
        return coverage(request, matrix(request));
    }

    private Coverage coverage(ExperimentRequest request, Matrix matrix) {
        List<RecordedRun> recorded = runs.coverageRuns().stream()
                .filter(row -> !"never_started".equals(row.get("failure_category")))
                .map(row -> new RecordedRun((String) row.get("id"), (String) row.get("status"),
                        row.get("success") instanceof Number number && number.intValue() == 1, RunViews.configuration(row, json)))
                .toList();
        List<CoverageRow> rows = matrix.combinations().stream().map(combo -> summarize(combo, recorded, request.repetitions())).toList();
        return new Coverage(rows, request.repetitions(), matrix.exclusions(), ExperimentParameters.context(
                matrix.combinations().stream().map(Combination::parameters).toList()));
    }

    public synchronized String launch(String id, Map<String, Integer> quantities, boolean fillMissing) {
        Selection design = load(id).selection();
        ExperimentRequest matrixRequest = design.matrix();
        if (!"coverage".equals(design.mode()) || !hasSelections(matrixRequest)) {
            throw new IllegalArgumentException("Save a coverage matrix before running combinations");
        }

        Matrix matrix = matrix(matrixRequest);
        Map<String, Integer> requested = new LinkedHashMap<>();
        if (fillMissing) {
            // Recompute coverage at launch so finished or newly queued work reduces the shortfall.
            coverage(matrixRequest, matrix).rows().stream().filter(row -> row.missing() > 0)
                    .forEach(row -> requested.put(row.id(), row.missing()));
        } else if (quantities != null) {
            requested.putAll(quantities);
        }
        if (requested.isEmpty() || requested.values().stream().anyMatch(count -> count == null || count < 1)) {
            throw new IllegalArgumentException("Choose a combination and a positive number of additional runs");
        }
        List<PlannedAttempt> selected = new ArrayList<>();
        for (Combination combo : matrix.combinations()) {
            Integer count = requested.remove(combo.id());
            if (count != null) {
                PlannedAttempt source = combo.attempt();
                for (int repeat = 0; repeat < count; repeat++) {
                    selected.add(new PlannedAttempt(source.taskId(), source.language(), source.agent(), source.model(),
                            source.toolingProfile(), repeat + 1, source.agentOptimized(), source.skillId(), source.skillName(), source.mcp()));
                }
            }
        }
        if (!requested.isEmpty() || selected.isEmpty()) {
            throw new IllegalArgumentException("The combinations changed. Refresh coverage and try again");
        }
        ExperimentRequest followUp = executionRequest(matrixRequest, design.name() + " follow-up");
        return experiments.startPlanned(followUp, "Follow-up for " + design.name(), selected, matrix.snapshots(), batchId -> {
            List<String> followUps = new ArrayList<>(design.followUpBatchIds());
            followUps.add(batchId);
            runs.addExperimentRunsToComparison(id, batchId);
            Selection updated = design.withFollowUps(followUps);
            runs.updateExperimentDesign(id, design.name(), design.description(), document(updated, runs.comparisonMembers(id)));
        });
    }

    Matrix matrix(ExperimentRequest request) {
        if (!hasSelections(request)) {
            throw new IllegalArgumentException("Select at least one task, language, agent and tooling profile");
        }
        // Coverage counts a configuration once. Repetitions are its desired sample size.
        ExperimentRequest single = executionRequest(request, request.name());
        ExperimentPlanner.Plan plan = planner.design(single);
        Map<AgentId, Map<String, String>> snapshots = new LinkedHashMap<>();
        Map<String, String> fingerprints = new LinkedHashMap<>();
        List<Combination> combinations = new ArrayList<>();
        for (PlannedAttempt attempt : plan.attempts()) {
            Map<String, String> snapshot = snapshots.computeIfAbsent(attempt.agent(), orchestrator::snapshotSettings);
            var task = tasks.require(attempt.taskId());
            var configuration = new LinkedHashMap<String, Object>();
            configuration.put("taskId", attempt.taskId());
            configuration.put("taskVersion", task.version());
            configuration.put("evaluatorVersion", task.evaluatorVersion());
            configuration.put("taskFingerprint", fingerprints.computeIfAbsent("task:" + task.id(),
                    key -> RunInputFingerprint.of(task.directory())));
            configuration.put("language", attempt.language().id());
            configuration.put("agent", attempt.agent().id());
            String model = attempt.model().isBlank() ? snapshot.getOrDefault("model", "") : attempt.model();
            configuration.put("model", model.isBlank() ? "Agent default" : model);
            Map<String, String> settings = new java.util.TreeMap<>(snapshot);
            settings.remove("model");
            configuration.put("agentSettings", settings);
            configuration.put("skillId", attempt.skillId());
            configuration.put("skillState", attempt.skillId() == null ? "disabled" : "recorded");
            if (attempt.skillId() != null) {
                var skill = skills.require(attempt.language(), attempt.skillId());
                configuration.put("skillFingerprint", fingerprints.computeIfAbsent(
                        "skill:" + attempt.language().id() + ":" + attempt.skillId(), key -> RunInputFingerprint.of(skill.source())));
                configuration.putAll(skill.provenance());
            }
            configuration.put("toolingProfile", attempt.toolingProfile().id());
            if (attempt.mcp() != null) {
                configuration.put("mcp", attempt.mcp().name());
                configuration.put("mcpFingerprint", RunInputFingerprint.text(json.writeValueAsString(attempt.mcp())));
            }
            configuration.put("promptFingerprint", orchestrator.promptFingerprint(task, attempt, request.performance()));
            configuration.put("agentOptimized", attempt.agentOptimized());
            // Use the same JSON representation as persisted runs, including numeric types.
            configuration.put("performance", json.readValue(json.writeValueAsString(request.performance()),
                    new TypeReference<Map<String, Object>>() {}));
            combinations.add(new Combination(RunInputFingerprint.text(json.writeValueAsString(configuration)), attempt, configuration));
        }
        return new Matrix(combinations, snapshots, plan.exclusions());
    }

    private CoverageRow summarize(Combination combo, List<RecordedRun> recorded, int target) {
        List<String> finished = new ArrayList<>();
        List<String> unverified = new ArrayList<>();
        List<String> inProgress = new ArrayList<>();
        int successful = 0;
        for (RecordedRun run : recorded) {
            Match match = match(combo.parameters(), run.parameters());
            if (match == Match.DIFFERENT || "skipped".equals(run.status())) {
                continue;
            }
            if (ACTIVE.contains(run.status())) {
                if (match == Match.EXACT) {
                    inProgress.add(run.id());
                }
            } else if (match == Match.EXACT) {
                finished.add(run.id());
                successful += run.success() ? 1 : 0;
            } else {
                unverified.add(run.id());
            }
        }
        PlannedAttempt attempt = combo.attempt();
        return new CoverageRow(combo.id(), attempt.taskId(), tasks.require(attempt.taskId()).title(), attempt.language().id(),
                attempt.agent().displayName(), (String) combo.parameters().get("model"),
                attempt.skillName() == null ? "Without a skill" : attempt.skillName(),
                attempt.toolingProfile().id() + (attempt.agentOptimized() ? " · optimized pass" : ""),
                finished.size(), successful, inProgress.size(), unverified.size(),
                Math.max(0, target - finished.size() - inProgress.size()), finished, inProgress, unverified);
    }

    enum Match { EXACT, UNVERIFIED, DIFFERENT }

    static Match match(Map<String, Object> expected, Map<String, Object> observed) {
        for (String identity : List.of("taskId", "language", "agent", "toolingProfile")) {
            if (!Objects.equals(expected.get(identity), observed.get(identity))) {
                return Match.DIFFERENT;
            }
        }
        boolean uncertain = false;
        for (var entry : expected.entrySet()) {
            String key = entry.getKey();
            if ("skillId".equals(key) && "unknown".equals(observed.get("skillState"))) {
                uncertain = true;
                continue;
            }
            if ("skillState".equals(key) && "unknown".equals(observed.get(key))) {
                uncertain = true;
                continue;
            }
            Object value = observed.get(key);
            if ("agentSettings".equals(key) && value instanceof Map<?, ?> map) {
                var comparable = new LinkedHashMap<>(map);
                comparable.remove("model");
                value = comparable;
            }
            if (value == null || "".equals(value)) {
                uncertain |= entry.getValue() != null;
            } else if (!Objects.equals(entry.getValue(), value)) {
                return Match.DIFFERENT;
            }
        }
        return uncertain ? Match.UNVERIFIED : Match.EXACT;
    }

    private Map<String, Object> requireComparison(String id) {
        return runs.findComparison(id).filter(row -> row.get("batch_id") == null)
                .orElseThrow(() -> new IllegalArgumentException("Unknown experiment"));
    }

    static ExperimentRequest executionRequest(ExperimentRequest request, String name) {
        return new ExperimentRequest(request.taskIds(), request.languages(), request.agents(),
                request.models(), request.toolingProfiles(), 1, request.concurrency(), request.timeout(), request.costBudgetUsd(),
                false, name, request.performance(), request.batchTimeout(), request.languageSkills(), request.agentModels(),
                List.of(), null, null, false, request.languageMcp());
    }

    static boolean hasSelections(ExperimentRequest request) {
        return request != null && request.taskIds() != null && !request.taskIds().isEmpty()
                && request.languages() != null && !request.languages().isEmpty()
                && request.agents() != null && !request.agents().isEmpty() && !request.toolingProfiles().isEmpty();
    }

    private static List<String> distinct(List<String> ids) {
        return ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
    }
}
