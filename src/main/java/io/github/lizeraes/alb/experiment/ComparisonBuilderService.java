package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.agent.AgentRegistry;
import io.github.lizeraes.alb.analysis.SpendEstimator;
import io.github.lizeraes.alb.analysis.comparison.OverviewSettings;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.AgentReadiness;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.SerializationFeature;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static io.github.lizeraes.alb.experiment.ExperimentDesignService.Match;
import static io.github.lizeraes.alb.experiment.ExperimentDesignService.executionRequest;

@Service
public class ComparisonBuilderService {
    private static final Set<String> ACTIVE = Set.of("queued", "preparing", "agent_running", "evaluating", "paused", "running");
    private static final int MAX_LAUNCH_RUNS = 1000;

    private final RunRepository runs;
    private final ExperimentDesignService designs;
    private final ExperimentService experiments;
    private final TaskCatalog tasks;
    private final AgentRegistry agents;
    private final EnvironmentManifest environment;
    private final JsonMapper json;
    private final TransactionTemplate transactions;
    private final SpendEstimator spend;

    public ComparisonBuilderService(RunRepository runs, ExperimentDesignService designs, ExperimentService experiments,
                                    TaskCatalog tasks, AgentRegistry agents, EnvironmentManifest environment,
                                    JsonMapper json, PlatformTransactionManager transactions, SpendEstimator spend) {
        this.runs = runs;
        this.designs = designs;
        this.experiments = experiments;
        this.tasks = tasks;
        this.agents = agents;
        this.environment = environment;
        this.json = json;
        this.transactions = new TransactionTemplate(transactions);
        this.spend = spend;
    }

    public record Sources(List<String> manual, Map<String, List<String>> batches, List<String> excluded, List<String> matching,
                          Boolean excludeSkills, Boolean excludeMcp) {
        public Sources(List<String> manual, Map<String, List<String>> batches, List<String> excluded) {
            this(manual, batches, excluded, null);
        }

        public Sources(List<String> manual, Map<String, List<String>> batches, List<String> excluded, List<String> matching) {
            this(manual, batches, excluded, matching, false, false);
        }

        public Sources {
            manual = manual == null ? List.of() : manual.stream().distinct().toList();
            batches = batches == null ? Map.of() : batches;
            excluded = excluded == null ? List.of() : excluded.stream().distinct().toList();
            matching = matching == null ? List.of() : matching.stream().distinct().toList();
            excludeSkills = Boolean.TRUE.equals(excludeSkills);
            excludeMcp = Boolean.TRUE.equals(excludeMcp);
        }

        Set<String> contributed() {
            Set<String> ids = new LinkedHashSet<>(manual);
            batches.values().forEach(ids::addAll);
            ids.addAll(matching);
            return ids;
        }

        Set<String> selected() {
            Set<String> ids = contributed();
            ids.removeAll(excluded);
            return ids;
        }
    }

    public record Configuration(String id, Map<String, String> labels, Map<String, Object> parameters) {}

    public record Plan(ExperimentRequest request, List<String> taskTypes, String version,
                       List<Configuration> configurations, Map<String, Integer> unsupported, Map<String, Object> context) {}

    public record Editor(Map<String, Object> fields, List<String> omittedMatches, List<String> omittedMissing) {}

    public record Draft(String name, String notes, String hypothesis, long revision, Sources sources, Plan plan, Editor editor,
                        OverviewSettings analysis) {
        public Draft(String name, String notes, String hypothesis, long revision, Sources sources, Plan plan) {
            this(name, notes, hypothesis, revision, sources, plan, null, null);
        }

        public Draft {
            sources = sources == null ? new Sources(null, null, null) : sources;
        }
    }

    public record Saved(String id, Draft draft) {}
    public record Evidence(String id, String fit, String status, boolean eligible, boolean pending, String reason) {}

    public record CoverageRow(Configuration configuration, List<String> selected, List<String> available,
                              List<String> pending, List<String> contextDifferences, int remaining, int toLaunch,
                              String status, String blocker) {}

    public record Coverage(List<CoverageRow> rows, List<Evidence> evidence, Map<String, SpendEstimator.Estimate> estimates,
                           Set<String> parameterExcluded) {}
    public record BatchPreview(List<String> all, List<String> matching, int outside, int unknown, int pending, int ineligible) {}
    public record Options(List<String> configurationIds, boolean reuse, List<String> chosen, Integer extra) {}
    public record ReviewRow(Configuration configuration, List<String> candidates, List<String> reuse,
                            int queued, String blocker) {}
    public record Review(String token, List<ReviewRow> rows, int reuseCount, int queueCount, String issue) {}
    public record Receipt(String previewFingerprint, String batchId, int added, int queued, List<String> reusedRunIds,
                          Map<String, Integer> queuedByConfiguration) {}
    public record Confirmation(Saved saved, Review review, Receipt receipt) {}

    private record Stored(Draft draft, Map<String, Receipt> receipts) {}
    private record Recorded(String id, String status, boolean available, boolean pending, String reason,
                            Map<String, Object> parameters) {}
    private record Resolved(Plan plan, Map<String, PlannedAttempt> attempts, Map<AgentId, Map<String, String>> snapshots,
                            Map<String, String> blockers, Map<AgentId, String> agentVersions) {}

    private static class StaleReview extends RuntimeException {
        private final Confirmation confirmation;

        StaleReview(Confirmation confirmation) {
            this.confirmation = confirmation;
        }
    }

    public Saved load(String id) {
        return new Saved(id, read(id).draft());
    }

    private Stored read(String id) {
        var comparison = runs.findComparison(id).filter(row -> row.get("batch_id") == null)
                .orElseThrow(() -> new IllegalArgumentException("Unknown comparison"));
        var node = RunViews.readObject(comparison.get("request_json"), json).get("builder");
        String name = (String) comparison.get("name");
        String notes = (String) comparison.get("description");
        List<String> membership = runs.comparisonMembers(id);
        if (node instanceof Map<?, ?>) {
            Stored state = json.convertValue(node, Stored.class);
            Draft draft = state.draft();
            List<String> manual = new ArrayList<>(draft.sources().manual());
            Set<String> contributed = draft.sources().contributed();
            membership.stream().filter(run -> !contributed.contains(run) && !draft.sources().excluded().contains(run))
                    .forEach(manual::add);
            return new Stored(new Draft(name, notes, draft.hypothesis(), draft.revision(),
                    new Sources(manual, draft.sources().batches(), draft.sources().excluded(), draft.sources().matching(),
                            draft.sources().excludeSkills(), draft.sources().excludeMcp()),
                    draft.plan(), draft.editor(), draft.analysis()), state.receipts());
        }

        var legacy = designs.load(id).selection();
        var sources = new LinkedHashMap<String, List<String>>();
        List<String> batchIds = new ArrayList<>(legacy.batchIds());
        batchIds.addAll(legacy.followUpBatchIds());
        Set<String> known = new LinkedHashSet<>(membership);
        batchIds.forEach(batch -> sources.put(batch, batchMembers(batch).stream().filter(known::contains).toList()));
        Set<String> batched = sources.values().stream().flatMap(List::stream).collect(Collectors.toSet());
        Set<String> manual = new LinkedHashSet<>(legacy.runIds());
        membership.stream().filter(run -> !batched.contains(run)).forEach(manual::add);
        Plan plan = ExperimentDesignService.hasSelections(legacy.matrix()) ? preview(legacy.matrix(), List.of()) : null;
        return new Stored(new Draft(name, notes, legacy.hypothesis(), 0,
                new Sources(List.copyOf(manual), sources, List.of()), plan), Map.of());
    }

    public synchronized Saved save(String id, Draft draft, boolean replacePlan) {
        if (draft.name() == null || draft.name().isBlank()) {
            throw new IllegalArgumentException("Enter a comparison title");
        }
        String resolved = id == null ? UUID.randomUUID().toString() : id;
        transactions.executeWithoutResult(transaction -> {
            Stored previous = id == null ? null : read(id);
            if (previous != null && previous.draft().revision() != draft.revision()) {
                throw new IllegalStateException("This comparison changed. Reopen it before saving your edits.");
            }
            Plan plan = previous == null ? null : previous.draft().plan();
            if (replacePlan) {
                plan = null;
                if (draft.plan() != null) {
                    plan = preview(draft.plan().request(), draft.plan().taskTypes());
                    if (!plan.version().equals(draft.plan().version())) {
                        throw new IllegalStateException("The resolved plan changed. Preview the plan again before saving.");
                    }
                    if (plan.configurations().isEmpty()) {
                        throw new IllegalArgumentException("The plan needs at least one supported configuration");
                    }
                }
            }
            Sources sources = validatedSources(draft.sources(), previous);
            var next = new Draft(draft.name().strip(), draft.notes(), draft.hypothesis(), draft.revision() + 1,
                    sources, plan, draft.editor(), draft.analysis());
            persist(resolved, new Stored(next, previous == null ? Map.of() : previous.receipts()), id == null);
        });
        return load(resolved);
    }

    private Sources validatedSources(Sources proposed, Stored previous) {
        Set<String> known = runs.coverageRuns(true).stream().map(row -> (String) row.get("id")).collect(Collectors.toSet());
        var batches = new LinkedHashMap<String, List<String>>();
        proposed.batches().forEach((batch, members) -> {
            List<String> saved = previous == null ? null : previous.draft().sources().batches().get(batch);
            if (!Objects.equals(saved, members) && !new LinkedHashSet<>(batchMembers(batch)).containsAll(members)) {
                throw new IllegalArgumentException("A batch snapshot contains runs outside that batch");
            }
            batches.put(batch, members.stream().distinct().filter(known::contains).toList());
        });
        if (!known.containsAll(proposed.manual())) {
            throw new IllegalArgumentException("A selected run no longer exists");
        }
        return new Sources(proposed.manual(), batches, proposed.excluded(),
                proposed.matching().stream().filter(known::contains).toList(), proposed.excludeSkills(), proposed.excludeMcp());
    }

    private void persist(String id, Stored state, boolean create) {
        Draft draft = state.draft();
        String document = json.writeValueAsString(Map.of("builder", state));
        if (create) {
            runs.insertComparison(id, null, draft.name(), draft.notes(), "Designed comparison", document);
        } else {
            runs.updateExperimentDesign(id, draft.name(), draft.notes(), document);
        }
        var selected = draft.sources().selected();
        if (draft.sources().excludeSkills() || draft.sources().excludeMcp()) {
            dataset().stream().filter(run -> excludedByParameters(draft.sources(), run.parameters()))
                    .forEach(run -> selected.remove(run.id()));
        }
        runs.replaceComparisonMembers(id, List.copyOf(selected));
    }

    public Plan preview(ExperimentRequest request, List<String> taskTypes) {
        return resolve(request, taskTypes, false).plan();
    }

    private Resolved resolve(ExperimentRequest request, List<String> taskTypes, boolean withBlockers) {
        var matrix = designs.matrix(request);
        var observed = environment.capture();
        var configurations = new LinkedHashMap<String, Configuration>();
        var attempts = new LinkedHashMap<String, PlannedAttempt>();
        var blockers = new LinkedHashMap<String, String>();
        var readiness = new LinkedHashMap<AgentId, String>();
        var agentVersions = new LinkedHashMap<AgentId, String>();
        var probed = new LinkedHashMap<AgentId, io.github.lizeraes.alb.agent.AgentStatus>();
        for (var combination : matrix.combinations()) {
            PlannedAttempt attempt = combination.attempt();
            var task = tasks.require(attempt.taskId());
            var parameters = new LinkedHashMap<>(combination.parameters());
            parameters.put("timeout", request.timeout() == null ? null : request.timeout().toString());
            String runtime = runtimeKey(attempt.language().id());
            Object version = observed.get(runtime);
            if (version != null && !"unavailable".equals(version)) {
                parameters.put(runtime, version);
            }
            var status = probed.computeIfAbsent(attempt.agent(), id -> agents.require(id).probe());
            String cliVersion = cleanVersion(status.version());
            if (cliVersion != null) {
                agentVersions.put(attempt.agent(), cliVersion);
                parameters.put("agentCliVersion", cliVersion);
            }
            String key = RunInputFingerprint.text(json.writeValueAsString(parameters));
            var labels = new LinkedHashMap<String, String>();
            labels.put("Task", task.title() + " · " + task.id());
            labels.put("Task type", task.category().displayName());
            labels.put("Language", attempt.language().displayName());
            labels.put("Coding agent", attempt.agent().displayName());
            labels.put("Model", (String) parameters.get("model"));
            labels.put("Skill", attempt.skillId() == null ? "Without a skill" : attempt.skillName() + " · " + attempt.skillId());
            labels.put("Tooling profile", attempt.toolingProfile().id());
            if (!attempt.mcpServers().isEmpty()) labels.put("MCP", experiments.mcpLabel(attempt));
            labels.put("Performance track", attempt.agentOptimized() ? "Agent optimized" : "Out of the box");
            configurations.putIfAbsent(key, new Configuration(key, labels, parameters));
            attempts.putIfAbsent(key, attempt);
            if (withBlockers) {
                String blocked = readiness.computeIfAbsent(attempt.agent(), this::agentBlocker);
                if (blocked.isEmpty() && (version == null || "unavailable".equals(version))) {
                    blocked = "The " + attempt.language().id() + " runtime could not be confirmed.";
                }
                if (blocked.isEmpty() && cliVersion == null) blocked = "The agent CLI version could not be confirmed.";
                if (!blocked.isEmpty()) blockers.put(key, blocked);
            }
        }
        List<Configuration> entries = List.copyOf(configurations.values());
        String version = RunInputFingerprint.text(json.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsString(List.of(request, entries.stream().map(Configuration::id).toList(), matrix.exclusions())));
        // Use the same display values and fixed/varying summary as the Launch batch preview.
        var context = ExperimentParameters.context(attempts.values().stream()
                .map(attempt -> experiments.plannedContext(attempt, matrix.snapshots().get(attempt.agent()))).toList());
        return new Resolved(new Plan(request, taskTypes == null ? List.of() : List.copyOf(taskTypes), version,
                entries, matrix.exclusions(), context), attempts, matrix.snapshots(), blockers, agentVersions);
    }

    private static String runtimeKey(String language) {
        return switch (language) {
            case "java" -> "javaVersion";
            case "python" -> "pythonVersion";
            case "javascript", "typescript" -> "nodeVersion";
            default -> "runtimeVersion";
        };
    }

    private static String cleanVersion(Object value) {
        if (value == null) return null;
        String version = io.github.lizeraes.alb.security.SecretRedactor.redact(value.toString());
        return version.isBlank() || "unavailable".equals(version) || "failed to start".equals(version) ? null : version;
    }

    private String agentBlocker(AgentId id) {
        var status = agents.statusOf(agents.require(id));
        return status.readiness() == AgentReadiness.READY ? "" : status.displayName() + " · " + status.readiness().label();
    }

    private List<Recorded> dataset() {
        return runs.coverageRuns(true).stream().map(this::recorded).toList();
    }

    private Recorded recorded(Map<String, Object> row) {
        String status = (String) row.get("status");
        boolean archived = row.get("archived") instanceof Number number && number.intValue() != 0;
        boolean usableFailure = "failed".equals(status) && !"infrastructure".equals(row.get("failure_kind"))
                && (row.get("build_success") != null || Set.of("test_failure", "build_failure")
                        .contains(Objects.toString(row.get("failure_category"), "")));
        boolean eligible = !archived && !RunViews.timedOut(row) && ("succeeded".equals(status) || usableFailure);
        boolean pending = !archived && ACTIVE.contains(status);
        var parameters = RunViews.configuration(row, json);
        String runtime = runtimeKey(Objects.toString(row.get("language"), ""));
        var observed = RunViews.readObject(row.get("environment_json"), json);
        String version = cleanVersion(observed.get(runtime));
        if (version != null) parameters.put(runtime, version);
        String cliVersion = cleanVersion(observed.get("agentCliVersion"));
        if (cliVersion != null) parameters.put("agentCliVersion", cliVersion);
        String reason = archived ? "Archived" : Objects.toString(row.get("failure_category"), status).replace('_', ' ');
        return new Recorded((String) row.get("id"), status, eligible, pending, reason, parameters);
    }

    private static boolean matchesSelection(Map<String, Object> expected, Map<String, Object> observed) {
        for (String key : List.of("taskId", "language", "agent", "toolingProfile", "mcpFingerprint")) {
            if (!Objects.equals(expected.get(key), observed.get(key))) return false;
        }
        if (!modelLabel(expected).equals(modelLabel(observed))
                || !Objects.equals(SkillLabels.storedId((String) expected.get("skillId")),
                                   SkillLabels.storedId((String) observed.get("skillId")))
                || Boolean.TRUE.equals(expected.get("agentOptimized")) != Boolean.TRUE.equals(observed.get("agentOptimized"))) {
            return false;
        }
        // A known change to a selected skill's contents is a change to that parameter.
        Object expectedSkill = expected.get("skillFingerprint");
        Object observedSkill = observed.get("skillFingerprint");
        return expectedSkill == null || observedSkill == null || expectedSkill.equals(observedSkill);
    }

    private static String modelLabel(Map<String, Object> parameters) {
        String model = Objects.toString(parameters.get("model"), "");
        return model.isBlank() ? "Agent default" : model;
    }

    private static boolean inPlan(Plan plan, Recorded run) {
        return plan == null || plan.configurations().stream()
                .anyMatch(configuration -> matchesSelection(configuration.parameters(), run.parameters()));
    }

    private static boolean excludedByParameters(Sources sources, Map<String, Object> parameters) {
        return sources.excludeSkills() && SkillLabels.storedId((String) parameters.get("skillId")) != null
                || sources.excludeMcp() && (!Objects.toString(parameters.get("mcpFingerprint"), "").isBlank()
                        || !Objects.toString(parameters.get("mcp"), "").isBlank());
    }

    private static Evidence evidence(Plan plan, Recorded run) {
        boolean match = inPlan(plan, run);
        String label = plan == null ? "No plan" : match ? "In plan" : "Outside plan";
        String reason;
        if (!match) {
            reason = "Recorded parameters differ from the selection";
        } else if (!run.available() && !run.pending()) {
            reason = run.reason();
        } else if (plan != null && plan.configurations().stream().noneMatch(configuration ->
                ExperimentDesignService.match(configuration.parameters(), run.parameters()) == Match.EXACT)) {
            reason = "Run provenance differs or is incomplete";
        } else {
            reason = "";
        }
        return new Evidence(run.id(), label, run.status(), run.available(), run.pending(), reason);
    }

    public boolean matchesRecordedPlan(Plan plan, Map<String, Object> row) {
        if (plan == null) return false;
        Recorded run = recorded(row);
        return run.available() && plan.configurations().stream().anyMatch(configuration ->
                matchesSelection(configuration.parameters(), run.parameters())
                        && ExperimentDesignService.match(configuration.parameters(), run.parameters()) == Match.EXACT);
    }

    public Coverage coverage(Draft draft) {
        Coverage coverage = coverage(draft, dataset(), null);
        if (coverage.rows().isEmpty()) return coverage;
        var ledger = spend.ledger();
        var estimates = new LinkedHashMap<String, SpendEstimator.Estimate>();
        coverage.rows().forEach(row -> estimates.put(row.configuration().id(), ledger.forecast(row.configuration().parameters())));
        return new Coverage(coverage.rows(), coverage.evidence(), estimates, coverage.parameterExcluded());
    }

    private Coverage coverage(Draft draft, List<Recorded> records, Resolved resolved) {
        Set<String> selected = draft.sources().selected();
        Set<String> excluded = new LinkedHashSet<>(draft.sources().excluded());
        Set<String> parameterExcluded = records.stream().filter(run -> excludedByParameters(draft.sources(), run.parameters()))
                .map(Recorded::id).collect(Collectors.toCollection(LinkedHashSet::new));
        excluded.addAll(parameterExcluded);
        selected.removeAll(parameterExcluded);
        Plan plan = draft.plan();
        Set<String> contributed = draft.sources().contributed();
        List<Evidence> evidence = records.stream().filter(run -> contributed.contains(run.id()) || draft.sources().excluded().contains(run.id()))
                .map(run -> parameterExcluded.contains(run.id())
                        ? new Evidence(run.id(), "Excluded", run.status(), false, false, "Excluded by skill or MCP filter")
                        : evidence(plan, run)).toList();
        if (plan == null) return new Coverage(List.of(), evidence, Map.of(), parameterExcluded);
        Map<AgentId, String> blockers = new LinkedHashMap<>();
        Set<String> current = new LinkedHashSet<>();
        if (resolved != null) {
            resolved.plan().configurations().forEach(configuration -> current.add(configuration.id()));
        }
        int target = plan.request().repetitions();
        List<CoverageRow> rows = new ArrayList<>();
        for (Configuration configuration : plan.configurations()) {
            if (excludedByParameters(draft.sources(), configuration.parameters())) continue;
            List<String> counted = new ArrayList<>();
            List<String> available = new ArrayList<>();
            List<String> pending = new ArrayList<>();
            List<String> contextDifferences = new ArrayList<>();
            for (Recorded run : records) {
                if (excluded.contains(run.id()) || !matchesSelection(configuration.parameters(), run.parameters())) continue;
                if (run.available() && ExperimentDesignService.match(configuration.parameters(), run.parameters()) != Match.EXACT) {
                    contextDifferences.add(run.id());
                }
                if (selected.contains(run.id())) {
                    if (run.available()) counted.add(run.id());
                    if (run.pending()) pending.add(run.id());
                } else if (run.available()) {
                    available.add(run.id());
                }
            }
            int remaining = Math.max(0, target - counted.size() - pending.size());
            String status = counted.size() >= target ? "Complete" : remaining == 0 ? "Pending"
                    : counted.isEmpty() ? "Missing" : "Partial";
            String blocker = resolved == null
                    ? blockers.computeIfAbsent(AgentId.fromId((String) configuration.parameters().get("agent")), this::agentBlocker)
                    : current.contains(configuration.id()) ? resolved.blockers().getOrDefault(configuration.id(), "")
                    : "The current task, skill, runtime or agent settings differ from the saved plan.";
            if (blocker.isEmpty() && !configuration.parameters().containsKey("agentCliVersion")) {
                blocker = "The agent CLI version was not confirmed when the plan was applied.";
            }
            if (blocker.isEmpty() && !configuration.parameters().containsKey(runtimeKey((String) configuration.parameters().get("language")))) {
                blocker = "The language runtime was not confirmed when the plan was applied.";
            }
            rows.add(new CoverageRow(configuration, counted, available, pending, contextDifferences, remaining,
                    Math.max(0, remaining - available.size()), status, blocker));
        }
        return new Coverage(rows, evidence, Map.of(), parameterExcluded);
    }

    private List<String> batchMembers(String id) {
        var ids = new LinkedHashSet<String>();
        runs.listRuns(id, null, null, null, null, null, true, null, true).forEach(row -> ids.add((String) row.get("id")));
        return List.copyOf(ids);
    }

    public BatchPreview batch(String id, Draft draft, boolean finishedOnly) {
        runs.findExperiment(id).orElseThrow(() -> new IllegalArgumentException("Unknown batch"));
        Set<String> members = new LinkedHashSet<>(batchMembers(id));
        Set<String> excluded = new LinkedHashSet<>(draft.sources().excluded());
        List<String> all = new ArrayList<>();
        List<String> matching = new ArrayList<>();
        int outside = 0, unknown = 0, pending = 0, ineligible = 0;
        for (Recorded run : dataset()) {
            if (!members.contains(run.id())) continue;
            all.add(run.id());
            if (excluded.contains(run.id()) || excludedByParameters(draft.sources(), run.parameters())) continue;
            boolean match = inPlan(draft.plan(), run);
            if (!match) outside++;
            if (match && draft.plan() != null && draft.plan().configurations().stream().noneMatch(configuration ->
                    ExperimentDesignService.match(configuration.parameters(), run.parameters()) == Match.EXACT)) unknown++;
            if (run.pending()) pending++;
            if (!run.available() && !run.pending()) ineligible++;
            if (match && (run.available() || (!finishedOnly && run.pending()))) {
                matching.add(run.id());
            }
        }
        return new BatchPreview(all, matching, outside, unknown, pending, ineligible);
    }

    public List<Map<String, Object>> primaryEvidence(String id, List<Map<String, Object>> rows) {
        if (id == null) return rows;
        var comparison = runs.findComparison(id).orElse(null);
        if (comparison == null || !RunViews.readObject(comparison.get("request_json"), json).containsKey("builder")) {
            return rows;
        }
        Draft draft = read(id).draft();
        Set<String> candidates = draft.sources().selected();
        return rows.stream().filter(row -> candidates.contains(row.get("id"))).filter(row -> {
            Recorded run = recorded(row);
            return run.available() && !excludedByParameters(draft.sources(), run.parameters()) && inPlan(draft.plan(), run);
        }).toList();
    }

    public Review review(String id, Options options) {
        Draft draft = read(id).draft();
        return review(draft, options, resolveForLaunch(draft));
    }

    private Resolved resolveForLaunch(Draft draft) {
        if (draft.plan() == null) throw new IllegalArgumentException("Define coverage first");
        return resolve(draft.plan().request(), draft.plan().taskTypes(), true);
    }

    private Review review(Draft draft, Options options, Resolved resolved) {
        if (options.extra() != null && (options.extra() < 1 || options.extra() > MAX_LAUNCH_RUNS)) {
            throw new IllegalArgumentException("Enter a positive number of additional runs up to " + MAX_LAUNCH_RUNS);
        }
        Set<String> scope = options.configurationIds() == null ? null : new LinkedHashSet<>(options.configurationIds());
        Set<String> chosen = options.chosen() == null ? null : new LinkedHashSet<>(options.chosen());
        Set<String> allocated = new LinkedHashSet<>();
        List<ReviewRow> preview = new ArrayList<>();
        List<CoverageRow> coverage = coverage(draft, dataset(), resolved).rows();
        for (CoverageRow row : coverage) {
            if (scope != null && !scope.contains(row.configuration().id())) continue;
            List<String> candidates = row.available().stream().filter(id -> !allocated.contains(id)).toList();
            List<String> reuse = !options.reuse() ? List.of()
                    : chosen != null ? candidates.stream().filter(chosen::contains).toList()
                    : candidates.stream().limit(row.remaining()).toList();
            allocated.addAll(reuse);
            int queued = options.extra() == null ? Math.max(0, row.remaining() - reuse.size()) : options.extra();
            preview.add(new ReviewRow(row.configuration(), candidates, reuse, row.blocker().isEmpty() ? queued : 0,
                    queued > 0 ? row.blocker() : ""));
        }
        int reuseCount = preview.stream().mapToInt(row -> row.reuse().size()).sum();
        long total = preview.stream().mapToLong(ReviewRow::queued).sum();
        String issue = total > MAX_LAUNCH_RUNS ? "Choose a smaller scope. A launch is limited to " + MAX_LAUNCH_RUNS + " runs." : "";
        var relevantCoverage = coverage.stream().filter(row -> scope == null || scope.contains(row.configuration().id())).toList();
        String token = RunInputFingerprint.text(json.writeValueAsString(List.of(draft, options, relevantCoverage, preview)));
        return new Review(token, preview, reuseCount, (int) total, issue);
    }

    public synchronized Confirmation confirm(String id, Options options, String token, String requestId) {
        if (requestId == null || requestId.isBlank()) throw new IllegalArgumentException("Missing request ID");
        Stored state = read(id);
        var previous = state.receipts().get(requestId);
        if (previous != null) {
            if (!previous.previewFingerprint().equals(token)) throw new IllegalArgumentException("This request ID was already used");
            return new Confirmation(new Saved(id, state.draft()), null, previous);
        }
        Draft draft = state.draft();
        if (draft.plan() == null) return new Confirmation(new Saved(id, draft), null, null);
        Resolved resolved = resolveForLaunch(draft);
        Review current = review(draft, options, resolved);
        if (!current.token().equals(token)) return new Confirmation(new Saved(id, draft), current, null);
        if (!current.issue().isEmpty() || current.reuseCount() + current.queueCount() == 0) {
            throw new IllegalArgumentException(current.issue().isEmpty() ? "No existing or new runs to add" : current.issue());
        }

        List<PlannedAttempt> attempts = new ArrayList<>();
        for (ReviewRow row : current.rows()) {
            if (row.queued() == 0) continue;
            PlannedAttempt source = resolved.attempts().get(row.configuration().id());
            for (int repeat = 1; repeat <= row.queued(); repeat++) {
                attempts.add(source.withAttemptNumber(repeat));
            }
        }
        // Check the database again while holding the same transaction that writes the membership and queued runs.
        Runnable revalidate = () -> {
            Draft latest = read(id).draft();
            Review refreshed = latest.plan() == null ? null : review(latest, options, resolved);
            if (refreshed == null || !refreshed.token().equals(token)) {
                throw new StaleReview(new Confirmation(new Saved(id, latest), refreshed, null));
            }
        };
        try {
            if (attempts.isEmpty()) {
                transactions.executeWithoutResult(transaction -> {
                    revalidate.run();
                    finish(id, state, current, requestId, null);
                });
            } else {
                var request = executionRequest(draft.plan().request(), draft.name() + " follow-up");
                experiments.startPlanned(request, "Follow-up for " + draft.name(), attempts, resolved.snapshots(),
                        resolved.agentVersions(), revalidate, batch -> finish(id, state, current, requestId, batch));
            }
        } catch (StaleReview stale) {
            return stale.confirmation;
        }
        Stored saved = read(id);
        return new Confirmation(new Saved(id, saved.draft()), null, saved.receipts().get(requestId));
    }

    private void finish(String id, Stored state, Review review, String requestId, String batchId) {
        Draft draft = state.draft();
        var manual = new LinkedHashSet<>(draft.sources().manual());
        review.rows().forEach(row -> manual.addAll(row.reuse()));
        var batches = new LinkedHashMap<>(draft.sources().batches());
        if (batchId != null) batches.put(batchId, batchMembers(batchId));
        var sources = new Sources(List.copyOf(manual), batches, draft.sources().excluded(), draft.sources().matching(),
                draft.sources().excludeSkills(), draft.sources().excludeMcp());
        var receipts = new LinkedHashMap<>(state.receipts());
        var quantities = new LinkedHashMap<String, Integer>();
        review.rows().stream().filter(row -> row.queued() > 0)
                .forEach(row -> quantities.put(row.configuration().id(), row.queued()));
        receipts.put(requestId, new Receipt(review.token(), batchId, review.reuseCount(), review.queueCount(),
                review.rows().stream().flatMap(row -> row.reuse().stream()).toList(), quantities));
        persist(id, new Stored(new Draft(draft.name(), draft.notes(), draft.hypothesis(),
                draft.revision() + 1, sources, draft.plan(), draft.editor(), draft.analysis()), receipts), false);
    }
}
