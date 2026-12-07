package io.alb.shop;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class Bench {
    public static void main(String[] args) {
        int warmup = envInt("ALB_PERF_WARMUP", 5);
        int iters = Math.max(1, envInt("ALB_PERF_ITERS", 20));
        long workload = Math.max(1_000, envLong("ALB_PERF_WORKLOAD", 10_000));
        Shop shop = new Shop();
        Order order = new Order(
                new Customer("c", Loyalty.GOLD),
                List.of(new LineItem("a", 10, 500)),
                new Address("US-CA"),
                new Payment(PaymentKind.CARD),
                "SAVE10"
        );
        for (int i = 0; i < warmup; i++) {
            shop.price(order);
        }
        List<Long> samples = new ArrayList<>(iters);
        long runStart = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            long s = System.nanoTime();
            for (int n = 0; n < workload; n++) {
                shop.price(order);
            }
            samples.add((System.nanoTime() - s) / 1_000_000L);
        }
        long executionMs = (System.nanoTime() - runStart) / 1_000_000L;
        Collections.sort(samples);
        int n = samples.size();
        double ops = executionMs == 0 ? iters * workload : (iters * (double) workload * 1000.0) / executionMs;
        System.out.printf(
                "{\"runtime\":\"%s\",\"track\":\"%s\",\"p50_ms\":%d,\"p95_ms\":%d,\"p99_ms\":%d,\"throughput_ops\":%.4f,\"execution_ms\":%d}%n",
                env("ALB_PERF_RUNTIME", "default"),
                env("ALB_PERF_TRACK", "out_of_the_box"),
                samples.get((int) Math.floor(0.50 * (n - 1))),
                samples.get((int) Math.floor(0.95 * (n - 1))),
                samples.get((int) Math.floor(0.99 * (n - 1))),
                ops,
                executionMs
        );
    }

    private static int envInt(String key, int fallback) {
        try {
            String value = System.getenv(key);
            return value == null || value.isBlank() ? fallback : Integer.parseInt(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static long envLong(String key, long fallback) {
        try {
            String value = System.getenv(key);
            return value == null || value.isBlank() ? fallback : Long.parseLong(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
