package io.github.lizeraes.alb.analysis;

import io.github.lizeraes.alb.agent.ModelSnapshot;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * List-price spend for a batch. Missing tokens or unknown models stay unpriced
 * instead of counting as $0.
 */
@Component
public class SpendEstimator {

    public static final String NOTE = "List-price estimate from published API rates. Not an invoice.";

    private final RunRepository repository;

    public SpendEstimator(RunRepository repository) {
        this.repository = repository;
    }

    public record BatchSpend(Double estimatedUsd, int pricedRuns, int unpricedRuns) {
        public static BatchSpend empty() {
            return new BatchSpend(null, 0, 0);
        }
    }

    public Map<String, BatchSpend> byExperiment() {
        return aggregate(repository.spendInputs(null));
    }

    public BatchSpend forExperiment(String experimentId) {
        if (experimentId == null || experimentId.isBlank()) {
            return BatchSpend.empty();
        }
        return aggregate(repository.spendInputs(experimentId))
                .getOrDefault(experimentId, BatchSpend.empty());
    }

    public BatchSpend forToday() {
        ZoneId zone = ZoneId.systemDefault();
        Instant start = LocalDate.now(zone).atStartOfDay(zone).toInstant();
        return sumRows(repository.spendInputsSince(start));
    }

    private BatchSpend sumRows(List<Map<String, Object>> rows) {
        List<Optional<Double>> estimates = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            estimates.add(usd(
                    resolveModel(row),
                    str(row.get("agent")),
                    asLong(row.get("input_tokens")),
                    asLong(row.get("output_tokens")),
                    asLong(row.get("cached_tokens"))
            ));
        }
        return fromRunEstimates(estimates);
    }

    public String resolveModel(Map<String, Object> row) {
        String existing = usableModel(row.get("model_snapshot"));
        if (existing == null) {
            existing = usableModel(row.get("model"));
        }
        if (existing != null) {
            return existing;
        }
        String id = firstNonBlank(row.get("id"), row.get("run_id"));
        if (id == null) {
            return null;
        }
        Optional<String> found = ModelSnapshot.fromEvents(repository.eventsFor(id));
        found.ifPresent(model -> {
            repository.updateRun(id, Map.of("model_snapshot", model));
            row.put("model_snapshot", model);
        });
        return found.orElse(null);
    }

    public static Optional<Double> usd(String model, long input, long output, long cached) {
        return usd(model, null, input, output, cached);
    }

    public static Optional<Double> usd(String model, String agent, long input, long output, long cached) {
        if (input <= 0 && output <= 0) {
            return Optional.empty();
        }
        Map<String, Double> metrics = new LinkedHashMap<>();
        metrics.put("tokens.input", (double) Math.max(0, input));
        metrics.put("tokens.output", (double) Math.max(0, output));
        if (cached > 0) {
            metrics.put("tokens.cached", (double) cached);
        }
        return ModelPriceBook.estimateCents(model, agent, metrics).map(cents -> cents / 100.0);
    }

    static String fallbackModel(String agent) {
        return ModelPriceBook.fallbackModel(agent);
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    public static void attach(Map<String, Object> body, BatchSpend spend) {
        BatchSpend value = spend == null ? BatchSpend.empty() : spend;
        body.put("estimatedCostUsd", value.estimatedUsd());
        body.put("pricedRuns", value.pricedRuns());
        body.put("unpricedRuns", value.unpricedRuns());
        body.put("costNote", NOTE);
    }

    public static BatchSpend fromRunEstimates(List<Optional<Double>> estimates) {
        double sum = 0;
        int priced = 0;
        int unpriced = 0;
        for (Optional<Double> estimate : estimates) {
            if (estimate.isPresent()) {
                sum += estimate.get();
                priced++;
            } else {
                unpriced++;
            }
        }
        return new BatchSpend(priced == 0 ? null : sum, priced, unpriced);
    }

    private Map<String, BatchSpend> aggregate(List<Map<String, Object>> rows) {
        Map<String, double[]> sums = new LinkedHashMap<>();
        Map<String, int[]> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String experimentId = String.valueOf(row.get("experiment_id"));
            sums.putIfAbsent(experimentId, new double[]{0});
            counts.putIfAbsent(experimentId, new int[]{0, 0});
            Optional<Double> usd = usd(
                    resolveModel(row),
                    str(row.get("agent")),
                    asLong(row.get("input_tokens")),
                    asLong(row.get("output_tokens")),
                    asLong(row.get("cached_tokens"))
            );
            if (usd.isPresent()) {
                sums.get(experimentId)[0] += usd.get();
                counts.get(experimentId)[0]++;
            } else {
                counts.get(experimentId)[1]++;
            }
        }
        Map<String, BatchSpend> result = new LinkedHashMap<>();
        for (String experimentId : counts.keySet()) {
            int priced = counts.get(experimentId)[0];
            int unpriced = counts.get(experimentId)[1];
            result.put(experimentId, new BatchSpend(priced == 0 ? null : sums.get(experimentId)[0], priced, unpriced));
        }
        return result;
    }

    private static String usableModel(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).strip();
        if (text.isBlank() || "null".equals(text) || "auto".equalsIgnoreCase(text) || "default".equalsIgnoreCase(text)) {
            return null;
        }
        return text;
    }

    private static String firstNonBlank(Object... values) {
        for (Object value : values) {
            String text = usableModel(value);
            if (text != null) {
                return text;
            }
        }
        return null;
    }

    private static long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return (long) Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
