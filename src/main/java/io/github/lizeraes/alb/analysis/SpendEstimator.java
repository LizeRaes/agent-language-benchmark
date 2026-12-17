package io.github.lizeraes.alb.analysis;

import io.github.lizeraes.alb.catalog.SkillLabels;
import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.experiment.PlannedAttempt;
import io.github.lizeraes.alb.experiment.RunViews;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

@Component
public class SpendEstimator {
    public static final String NOTE = "Planning estimate from reported costs, API list prices, or historical runs. See docs/COST_ESTIMATES.md.";
    private static final long DEFAULT_INPUT = 10_000;
    private static final long DEFAULT_OUTPUT = 2_000;
    private static final double DEFAULT_SECONDS = 60;
    private static final double TIMEOUT_DURATION_MULTIPLIER = 1.5;
    // Used only when neither history nor a rate in the price book is available.
    private static final double GENERIC_DEFAULT_USD = 0.06;
    private static final List<String> ACTIVE = List.of("queued", "preparing", "agent_running", "evaluating", "paused", "running");

    private final RunRepository repository;
    private final TaskCatalog tasks;
    private final JsonMapper json;

    public SpendEstimator(RunRepository repository, TaskCatalog tasks, JsonMapper json) {
        this.repository = repository;
        this.tasks = tasks;
        this.json = json;
    }

    public record Estimate(double costUsd, double agentSeconds, boolean assumedCost, boolean assumedTime) {}
    public record TaskTimeEstimate(double agentSeconds, int sampleCount, String scope, boolean fromTimeouts) {}
    public record RunEstimate(double spentUsd, Estimate total, String method) {}
    public record BatchSpend(double estimatedUsd, double projectedUsd, double agentSeconds,
                             int pricedRuns, int imputedRuns, int assumedRuns) {}

    record Key(String task, String category, String agent, String skill, String mcp, String model) {}
    record Sample(Key key, Double usd, Double seconds, boolean timedOut) {
        Sample(Key key, Double usd, Double seconds) {
            this(key, usd, seconds, false);
        }
    }
    private record Entry(Map<String, Object> row, Key key, Double direct, Double seconds) {}

    public Ledger ledger() {
        return new Ledger(repository.spendInputs());
    }

    public Estimate forecast(List<PlannedAttempt> attempts) {
        Ledger ledger = ledger();
        return total(attempts.stream().map(ledger::forecast).toList());
    }

    public Map<String, TaskTimeEstimate> taskTimes() {
        var samples = ledger().samples;
        Map<String, TaskTimeEstimate> estimates = new LinkedHashMap<>();
        for (var task : tasks.all()) {
            estimates.put(task.id(), taskTime(task.id(), task.category().id(), samples));
        }
        return estimates;
    }

    static TaskTimeEstimate taskTime(String task, String category, List<Sample> samples) {
        var target = new Key(task, category, null, null, null, null);
        var durations = durationCohort(target, samples);
        if (durations.isEmpty()) return new TaskTimeEstimate(DEFAULT_SECONDS, 0, "assumption", false);
        var reference = durations.getFirst().key();
        String scope = same(task, reference.task()) ? "task" : same(category, reference.category()) ? "category" : "all";
        return new TaskTimeEstimate(meanDuration(durations), durations.size(), scope, durations.getFirst().timedOut());
    }

    public Map<String, BatchSpend> byExperiment() {
        Ledger ledger = ledger();
        Map<String, List<RunEstimate>> groups = new LinkedHashMap<>();
        ledger.entries.forEach((id, entry) -> {
            String batch = text(entry.row().get("experiment_id"));
            if (batch != null) groups.computeIfAbsent(batch, ignored -> new ArrayList<>()).add(ledger.run(id, null));
        });
        Map<String, BatchSpend> result = new LinkedHashMap<>();
        groups.forEach((batch, estimates) -> result.put(batch, summarize(estimates)));
        return result;
    }

    public BatchSpend forExperiment(String id) {
        Ledger ledger = ledger();
        return ledger.summarizeWhere(row -> Objects.equals(id, row.get("experiment_id")));
    }

    public BatchSpend forToday() {
        ZoneId zone = ZoneId.systemDefault();
        Instant start = LocalDate.now(zone).atStartOfDay(zone).toInstant();
        return ledger().summarizeWhere(row -> {
            Instant time = time(row.get("agent_started_at"), row.get("started_at"), row.get("created_at"));
            return time != null && !time.isBefore(start);
        });
    }

    public final class Ledger {
        private final Map<String, Entry> entries = new LinkedHashMap<>();
        private final Map<Key, Estimate> forecasts = new HashMap<>();
        private final List<Sample> samples;
        private final Instant now = Instant.now();

        Ledger(List<Map<String, Object>> rows) {
            var history = new ArrayList<Sample>();
            for (var row : rows) {
                var config = RunViews.configuration(row, json);
                var key = key(row, config);
                Double direct = directCost(row);
                String status = text(row.get("status"));
                boolean completed = completedWork(status);
                Double seconds = elapsed(row, config, now);
                entries.put(text(row.get("run_id")), new Entry(row, key, direct, seconds));
                if (completed && !positive(row.get("archived")) && (direct != null || seconds != null)) {
                    history.add(new Sample(key, direct, seconds != null && seconds > 0 ? seconds : null));
                } else if ("timed_out".equals(status) && !positive(row.get("archived")) && seconds != null && seconds > 0) {
                    history.add(new Sample(key, null, seconds, true));
                }
            }
            samples = List.copyOf(history);
        }

        public Map<String, Object> input(String id) {
            Entry entry = entries.get(id);
            return entry == null ? Map.of() : entry.row();
        }

        public Estimate forecast(PlannedAttempt attempt) {
            return forecast(new Key(attempt.taskId(), category(attempt.taskId(), null), attempt.agent().id(),
                    Objects.toString(SkillLabels.storedId(attempt.skillId()), "without"),
                    Objects.toString(attempt.mcpName(), "without"), attempt.model()));
        }

        public Estimate forecast(Map<String, Object> configuration) {
            return forecast(key(Map.of(), configuration));
        }

        private Estimate forecast(Key key) {
            return forecasts.computeIfAbsent(key, k -> forecastFor(k, samples));
        }

        public RunEstimate run(String id, Map<String, Object> live) {
            Entry entry = entries.get(id);
            if (entry == null) return new RunEstimate(0, new Estimate(0, 0, false, false), "not_started");
            var row = entry.row();
            String status = text(live == null ? row.get("status") : live.get("status"));
            boolean evaluating = "evaluating".equals(status);
            boolean unfinished = ACTIVE.contains(Objects.toString(status, "")) && !evaluating;
            Double seconds = entry.seconds();
            if (live != null && (unfinished || evaluating && row.get("agent_ended_at") == null || seconds == null)
                    && live.get("startedAt") != null) {
                seconds = number(live.get("elapsedSeconds"));
            }
            Double direct = entry.direct();
            if (direct == null && live != null) direct = number(live.get("estimatedCostUsd"));
            boolean everyStageCompleted = completedWork(status) || evaluating;
            boolean started = seconds != null || direct != null || everyStageCompleted
                    || time(row.get("agent_started_at"), row.get("started_at"), live == null ? null : live.get("startedAt")) != null;
            Estimate forecast = forecast(entry.key());
            if (!started) return new RunEstimate(0, unfinished ? forecast : new Estimate(0, 0, false, false), "not_started");

            double agentSeconds = seconds == null ? forecast.agentSeconds() : seconds;
            double accrued;
            String method;
            if (direct != null) {
                accrued = direct;
                method = number(row.get("reported_usd")) != null ? "reported" : "tokens";
            } else if (everyStageCompleted) {
                accrued = forecast.costUsd();
                method = forecast.assumedCost() ? "assumption" : "history";
            } else {
                var paired = cohort(entry.key(), samples, sample -> sample.usd() != null && sample.seconds() != null);
                double rate = paired.isEmpty() ? forecast.costUsd() / forecast.agentSeconds()
                        : paired.stream().mapToDouble(Sample::usd).sum() / paired.stream().mapToDouble(Sample::seconds).sum();
                accrued = rate * agentSeconds;
                method = paired.isEmpty() && (forecast.assumedCost() || forecast.assumedTime()) ? "assumption" : "elapsed";
            }
            return new RunEstimate(accrued, new Estimate(unfinished ? Math.max(accrued, forecast.costUsd()) : accrued,
                    unfinished ? Math.max(agentSeconds, forecast.agentSeconds()) : agentSeconds,
                    "assumption".equals(method) || unfinished && forecast.assumedCost(),
                    (seconds == null || unfinished) && forecast.assumedTime()), method);
        }

        BatchSpend summarizeWhere(Predicate<Map<String, Object>> selected) {
            return summarize(entries.entrySet().stream().filter(entry -> selected.test(entry.getValue().row()))
                    .map(entry -> run(entry.getKey(), null)).toList());
        }
    }

    private Key key(Map<String, Object> row, Map<String, Object> config) {
        String task = text(config.get("taskId"));
        String skill = SkillLabels.storedId(text(config.get("skillId")));
        String mcp = text(config.get("mcp"));
        boolean planned = row.isEmpty();
        return new Key(task, category(task, text(row.get("category"))), text(config.get("agent")),
                skill != null ? skill : planned || "disabled".equals(config.get("skillState")) ? "without" : null,
                mcp != null ? mcp : planned || RunViews.mcpDisabled(config) ? "without" : null,
                text(row.getOrDefault("model", config.get("model"))));
    }

    private String category(String task, String recorded) {
        return task == null ? recorded : tasks.find(task).map(item -> item.category().id()).orElse(recorded);
    }

    static Estimate forecastFor(Key target, List<Sample> samples) {
        var costs = cohort(target, samples, sample -> sample.usd() != null);
        var durations = durationCohort(target, samples);
        double usd = costs.isEmpty() ? assumption(target) : costs.stream().mapToDouble(Sample::usd).average().orElseThrow();
        double seconds = durations.isEmpty() ? DEFAULT_SECONDS : meanDuration(durations);
        return new Estimate(usd, seconds, costs.isEmpty(), durations.isEmpty());
    }

    private static List<Sample> cohort(Key target, List<Sample> samples, Predicate<Sample> hasMetric) {
        return preferSettings(target, scope(target, samples, hasMetric));
    }

    private static List<Sample> durationCohort(Key target, List<Sample> samples) {
        var durations = scope(target, samples, sample -> sample.seconds() != null);
        var completed = durations.stream().filter(sample -> !sample.timedOut()).toList();
        return preferSettings(target, completed.isEmpty() ? durations : completed);
    }

    private static double meanDuration(List<Sample> durations) {
        return durations.stream().mapToDouble(sample -> sample.seconds() * (sample.timedOut() ? TIMEOUT_DURATION_MULTIPLIER : 1))
                .average().orElseThrow();
    }

    private static List<Sample> scope(Key target, List<Sample> samples, Predicate<Sample> hasMetric) {
        List<Sample> available = samples.stream().filter(hasMetric).toList();
        List<Sample> sameTask = matching(available, key -> same(target.task(), key.task()));
        List<Sample> sameCategory = sameTask.isEmpty() ? matching(available, key -> same(target.category(), key.category())) : sameTask;
        return sameCategory.isEmpty() ? available : sameCategory;
    }

    private static List<Sample> preferSettings(Key target, List<Sample> scope) {
        List<Sample> agent = prefer(scope, key -> same(target.agent(), key.agent()));
        List<Sample> skill = prefer(agent, key -> same(target.skill(), key.skill()));
        return prefer(skill, key -> same(target.mcp(), key.mcp()));
    }

    private static boolean same(String expected, String actual) {
        return expected != null && expected.equals(actual);
    }

    private static List<Sample> matching(List<Sample> samples, Predicate<Key> predicate) {
        return samples.stream().filter(sample -> predicate.test(sample.key())).toList();
    }

    private static List<Sample> prefer(List<Sample> samples, Predicate<Key> predicate) {
        var matched = matching(samples, predicate);
        return matched.isEmpty() ? samples : matched;
    }

    private static double assumption(Key key) {
        return usd(key.model(), key.agent(), DEFAULT_INPUT, DEFAULT_OUTPUT, 0)
                .or(() -> usd(null, key.agent(), DEFAULT_INPUT, DEFAULT_OUTPUT, 0)).orElse(GENERIC_DEFAULT_USD);
    }

    private static boolean completedWork(String status) {
        return "succeeded".equals(status) || "failed".equals(status);
    }

    private static Double elapsed(Map<String, Object> row, Map<String, Object> config, Instant now) {
        Double activeMillis = number(row.get("agent_active_ms"));
        if (activeMillis != null) return activeMillis / 1000;
        Double limit = timeoutSeconds(config.get("timeout"));
        Double millis = number(row.get("agent_ms"));
        if (millis != null && millis > 0 && (limit == null || millis / 1000 <= limit)) return millis / 1000;
        Instant start = time(row.get("agent_started_at"), row.get("started_at"));
        if (start == null) return null;
        String status = text(row.get("status"));
        Instant finished = time(row.get("finished_at"));
        Instant end = time(row.get("agent_ended_at"), finished);
        if ("cancelled".equals(status) || "timed_out".equals(status)) {
            if (end == null || finished == null || limit != null && secondsBetween(start, end) > limit) {
                Instant lastCli = time(row.get("last_cli_at"));
                if (lastCli != null && !lastCli.isBefore(start)) end = lastCli;
                else if (limit == null) return null;
            }
        } else if ("paused".equals(status) && end == null) {
            end = time(row.get("last_cli_at"), row.get("last_event_at"), start);
        }
        if (end == null) end = now;
        double seconds = secondsBetween(start, end);
        return limit == null ? seconds : Math.min(seconds, limit);
    }

    private static double secondsBetween(Instant start, Instant end) {
        return Math.max(0, Duration.between(start, end).toMillis() / 1000.0);
    }

    private static Double timeoutSeconds(Object value) {
        if (value == null) return null;
        try {
            Duration timeout = Duration.parse(value.toString());
            return timeout.isPositive() ? timeout.toMillis() / 1000.0 : null;
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static Double directCost(Map<String, Object> row) {
        Double reported = number(row.get("reported_usd"));
        if (reported != null) return reported;
        var metrics = new LinkedHashMap<String, Double>();
        tokenMetric(metrics, "tokens.input", row.get("input_tokens"));
        tokenMetric(metrics, "tokens.output", row.get("output_tokens"));
        tokenMetric(metrics, "tokens.cache_read", row.get("cached_tokens"));
        tokenMetric(metrics, "tokens.cache_creation", row.get("cache_creation"));
        tokenMetric(metrics, "tokens.reasoning", row.get("reasoning_tokens"));
        return ModelPriceBook.estimateCents(text(row.get("model")), text(row.get("agent")), metrics)
                .map(cents -> cents / 100).orElse(null);
    }

    private static void tokenMetric(Map<String, Double> metrics, String key, Object value) {
        if (positive(value)) metrics.put(key, number(value));
    }

    public static Optional<Double> usd(String model, long input, long output, long cached) {
        return usd(model, null, input, output, cached);
    }

    public static Optional<Double> usd(String model, String agent, long input, long output, long cached) {
        if (input <= 0 && output <= 0) return Optional.empty();
        var metrics = new LinkedHashMap<String, Double>();
        metrics.put("tokens.input", (double) Math.max(0, input));
        metrics.put("tokens.output", (double) Math.max(0, output));
        tokenMetric(metrics, "tokens.cached", cached);
        return ModelPriceBook.estimateCents(model, agent, metrics).map(cents -> cents / 100);
    }

    public static Estimate total(List<Estimate> estimates) {
        return new Estimate(estimates.stream().mapToDouble(Estimate::costUsd).sum(),
                estimates.stream().mapToDouble(Estimate::agentSeconds).sum(),
                estimates.stream().anyMatch(Estimate::assumedCost), estimates.stream().anyMatch(Estimate::assumedTime));
    }

    public static BatchSpend summarize(List<RunEstimate> estimates) {
        Estimate total = total(estimates.stream().map(RunEstimate::total).toList());
        int imputed = 0;
        int assumed = 0;
        double spent = 0;
        for (var estimate : estimates) {
            spent += estimate.spentUsd();
            if (List.of("history", "elapsed", "assumption").contains(estimate.method())) imputed++;
            if ("assumption".equals(estimate.method())) assumed++;
        }
        return new BatchSpend(spent, total.costUsd(), total.agentSeconds(), estimates.size(), imputed, assumed);
    }

    public static void attach(Map<String, Object> body, BatchSpend spend) {
        BatchSpend value = spend == null ? summarize(List.of()) : spend;
        body.put("estimatedCostUsd", value.estimatedUsd());
        body.put("estimatedTotalCostUsd", value.projectedUsd());
        body.put("estimatedAgentSeconds", value.agentSeconds());
        body.put("pricedRuns", value.pricedRuns());
        body.put("unpricedRuns", 0);
        body.put("imputedRuns", value.imputedRuns());
        body.put("assumedRuns", value.assumedRuns());
        body.put("costNote", NOTE);
    }

    private static boolean positive(Object value) {
        Double number = number(value);
        return number != null && number > 0;
    }

    private static Double number(Object value) {
        return value instanceof Number number && Double.isFinite(number.doubleValue()) && number.doubleValue() >= 0
                ? number.doubleValue() : null;
    }

    private static String text(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString().strip();
    }

    private static Instant time(Object... values) {
        for (Object value : values) {
            if (value == null) continue;
            try {
                return Instant.parse(value.toString());
            } catch (DateTimeParseException ignored) {
                // Older rows can lack valid timestamps.
            }
        }
        return null;
    }
}
