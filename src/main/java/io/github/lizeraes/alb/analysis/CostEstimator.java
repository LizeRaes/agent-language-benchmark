package io.github.lizeraes.alb.analysis;

import io.github.lizeraes.alb.domain.MetricSource;
import io.github.lizeraes.alb.domain.MetricValue;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Conservative cost estimates only. Subscription-authenticated CLIs do not
 * receive an invented invoice amount.
 */
@Component
public class CostEstimator {

    public static final String PRICING_VERSION = "exploratory-placeholder-2026-12";

    public Optional<MetricValue> estimate(List<MetricValue> metrics, boolean providerReportedCostPresent, boolean subscriptionLikely) {
        if (providerReportedCostPresent) {
            return Optional.empty();
        }
        if (subscriptionLikely) {
            return Optional.of(MetricValue.unavailable(
                    "cost.estimated_usd",
                    "Exact API cost is unavailable because this agent appears to be using a subscription or session login rather than metered API billing."
            ));
        }
        Double input = find(metrics, "tokens.input");
        Double output = find(metrics, "tokens.output");
        if (input == null && output == null) {
            return Optional.of(MetricValue.unavailable(
                    "cost.estimated_usd",
                    "No token usage was reported, so cost cannot be estimated. Pricing table " + PRICING_VERSION + "."
            ));
        }
        // Placeholder rates are intentionally coarse and labeled estimated.
        double usd = ((input == null ? 0 : input) * 3.00 + (output == null ? 0 : output) * 15.00) / 1_000_000.0;
        return Optional.of(new MetricValue(
                "cost.estimated_usd",
                usd,
                "USD",
                MetricSource.ESTIMATED,
                "Coarse estimate from token counts using pricing table " + PRICING_VERSION + ". Not an invoice."
        ));
    }

    private Double find(List<MetricValue> metrics, String name) {
        return metrics.stream()
                .filter(metric -> name.equals(metric.name()) && metric.value() != null)
                .map(MetricValue::value)
                .findFirst()
                .orElse(null);
    }
}
