package io.github.lizeraes.alb.analysis;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.DoubleSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class StatisticsService {

    public Map<String, Object> summarize(List<Double> values) {
        List<Double> clean = values.stream().filter(v -> v != null && !v.isNaN()).sorted().toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("n", clean.size());
        if (clean.isEmpty()) {
            result.put("median", null);
            result.put("mean", null);
            result.put("min", null);
            result.put("max", null);
            result.put("stdev", null);
            result.put("wilson95", null);
            return result;
        }
        result.put("median", median(clean));
        DoubleSummaryStatistics stats = clean.stream().mapToDouble(Double::doubleValue).summaryStatistics();
        result.put("mean", stats.getAverage());
        result.put("min", stats.getMin());
        result.put("max", stats.getMax());
        result.put("stdev", stdev(clean, stats.getAverage()));
        return result;
    }

    public Map<String, Object> successRate(int successes, int attempts) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("successes", successes);
        result.put("attempts", attempts);
        result.put("rate", attempts == 0 ? null : (double) successes / attempts);
        result.put("wilson95", attempts == 0 ? null : wilson(successes, attempts, 1.96));
        result.put("exploratory", attempts < 10);
        return result;
    }

    public double median(List<Double> sorted) {
        int n = sorted.size();
        if (n % 2 == 1) {
            return sorted.get(n / 2);
        }
        return (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    }

    public double stdev(List<Double> values, double mean) {
        if (values.size() < 2) {
            return 0;
        }
        double sum = 0;
        for (double value : values) {
            double d = value - mean;
            sum += d * d;
        }
        return Math.sqrt(sum / (values.size() - 1));
    }

    public Map<String, Double> wilson(int successes, int n, double z) {
        if (n <= 0) {
            return Map.of();
        }
        double p = (double) successes / n;
        double z2 = z * z;
        double denom = 1 + z2 / n;
        double centre = p + z2 / (2.0 * n);
        double margin = z * Math.sqrt((p * (1 - p) + z2 / (4.0 * n)) / n);
        Map<String, Double> interval = new LinkedHashMap<>();
        interval.put("low", Math.max(0, (centre - margin) / denom));
        interval.put("high", Math.min(1, (centre + margin) / denom));
        return interval;
    }

    public List<Map<String, Object>> groupRates(List<Map<String, Object>> runs, String key) {
        Map<String, int[]> groups = new LinkedHashMap<>();
        for (Map<String, Object> run : runs) {
            String group = String.valueOf(run.getOrDefault(key, "unknown"));
            int[] pair = groups.computeIfAbsent(group, ignored -> new int[2]);
            pair[1]++;
            Object success = run.get("success");
            if (Integer.valueOf(1).equals(asInt(success)) || Boolean.TRUE.equals(success) || "1".equals(String.valueOf(success))) {
                pair[0]++;
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        groups.forEach((name, pair) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", name);
            row.putAll(successRate(pair[0], pair[1]));
            rows.add(row);
        });
        rows.sort(Comparator.comparing(row -> String.valueOf(row.get("key"))));
        return rows;
    }

    private Integer asInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return null;
    }
}
