package io.alb.ledger;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class Bench {
    public static void main(String[] args) {
        long start = System.nanoTime();
        AccountLedger ledger = new AccountLedger();
        ledger.createAccount("hot");
        ledger.deposit("hot", 1_000_000_000L);
        long startupMs = (System.nanoTime() - start) / 1_000_000L;
        int warmup = envInt("ALB_PERF_WARMUP", 50);
        for (int i = 0; i < warmup; i++) {
            ledger.deposit("hot", 1);
            ledger.withdraw("hot", 1);
        }
        int n = Math.max(1, envInt("ALB_PERF_ITERS", 200));
        List<Long> samples = new ArrayList<>(n);
        long cpuStart = ManagementFactory.getThreadMXBean().isCurrentThreadCpuTimeSupported()
                ? ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime()
                : 0;
        long runStart = System.nanoTime();
        for (int i = 0; i < n; i++) {
            long s = System.nanoTime();
            ledger.deposit("hot", 1);
            ledger.withdraw("hot", 1);
            samples.add((System.nanoTime() - s) / 1_000_000L);
        }
        long executionMs = (System.nanoTime() - runStart) / 1_000_000L;
        Collections.sort(samples);
        long cpuMs = cpuStart == 0 ? 0 : (ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - cpuStart) / 1_000_000L;
        long p50 = samples.get((int) Math.floor(0.50 * (n - 1)));
        long p95 = samples.get((int) Math.floor(0.95 * (n - 1)));
        long p99 = samples.get((int) Math.floor(0.99 * (n - 1)));
        double throughput = executionMs == 0 ? n : (n * 1000.0) / executionMs;
        long memory = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        System.out.printf(
                "{\"runtime\":\"%s\",\"track\":\"%s\",\"startup_ms\":%d,\"cold_start_ms\":%d,\"warm_latency_ms\":%d,\"p50_ms\":%d,\"p95_ms\":%d,\"p99_ms\":%d,\"throughput_ops\":%.4f,\"peak_memory_bytes\":%d,\"cpu_time_ms\":%d,\"execution_ms\":%d}%n",
                env("ALB_PERF_RUNTIME", "default"), env("ALB_PERF_TRACK", "out_of_the_box"), startupMs, startupMs, p50, p50, p95, p99, throughput, memory, cpuMs, executionMs
        );
    }

    private static int envInt(String key, int fallback) {
        try {
            String value = System.getenv(key);
            if (value == null || value.isBlank()) {
                return fallback;
            }
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
