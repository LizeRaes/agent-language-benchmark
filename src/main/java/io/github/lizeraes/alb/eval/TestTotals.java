package io.github.lizeraes.alb.eval;

public record TestTotals(int passed, int failed, int skipped, int total, boolean parsed) {
    public static TestTotals empty() {
        return new TestTotals(0, 0, 0, 0, false);
    }

    public double passRate() {
        if (total <= 0) {
            return 0;
        }
        return (100.0 * passed) / total;
    }

    public boolean allPassed() {
        return parsed && failed == 0 && total > 0;
    }
}
