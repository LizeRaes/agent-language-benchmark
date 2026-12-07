package io.alb.pipeline;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class Bench {
    public static void main(String[] args) {
        int warmup = envInt("ALB_PERF_WARMUP", 5);
        int iters = Math.max(1, envInt("ALB_PERF_ITERS", 100));
        int workload = Math.max(1_000, envInt("ALB_PERF_WORKLOAD", 1_000_000));
        String runtime = env("ALB_PERF_RUNTIME", "default");

        List<Transaction> txs = new ArrayList<>(workload);
        for (int i = 0; i < workload; i++) {
            txs.add(new Transaction(
                    "acc-" + (i % 1024),
                    1 + (i % 99),
                    (i & 1) == 0 ? "DEPOSIT" : "WITHDRAW"
            ));
        }
        TransactionPipeline pipeline = new TransactionPipeline();

        long start = System.nanoTime();
        pipeline.summarize(txs.subList(0, Math.min(32, txs.size())));
        long startupMs = (System.nanoTime() - start) / 1_000_000L;

        for (int i = 0; i < warmup; i++) {
            pipeline.summarize(txs);
        }

        List<Long> samples = new ArrayList<>(iters);
        long cpuStart = ManagementFactory.getThreadMXBean().isCurrentThreadCpuTimeSupported()
                ? ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime()
                : 0;
        long runStart = System.nanoTime();
        boolean correct = true;
        for (int i = 0; i < iters; i++) {
            long s = System.nanoTime();
            List<AccountSummary> summaries = pipeline.summarize(txs);
            samples.add((System.nanoTime() - s) / 1_000_000L);
            if (summaries == null || summaries.size() != 1024) {
                correct = false;
            }
        }
        long executionMs = (System.nanoTime() - runStart) / 1_000_000L;
        Collections.sort(samples);
        int n = samples.size();
        long cpuMs = cpuStart == 0 ? 0 : (ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - cpuStart) / 1_000_000L;
        long p50 = samples.get((int) Math.floor(0.50 * (n - 1)));
        long p95 = samples.get((int) Math.floor(0.95 * (n - 1)));
        long p99 = samples.get((int) Math.floor(0.99 * (n - 1)));
        double ops = executionMs == 0 ? (double) iters * workload : (iters * (double) workload * 1000.0) / executionMs;
        long memory = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        System.out.printf(
                "{\"runtime\":\"%s\",\"track\":\"%s\",\"startup_ms\":%d,\"cold_start_ms\":%d,\"warm_latency_ms\":%d,\"p50_ms\":%d,\"p95_ms\":%d,\"p99_ms\":%d,\"throughput_ops\":%.4f,\"peak_memory_bytes\":%d,\"cpu_time_ms\":%d,\"execution_ms\":%d,\"correct\":%s}%n",
                runtime, env("ALB_PERF_TRACK", "out_of_the_box"), startupMs, startupMs, p50, p50, p95, p99, ops, memory, cpuMs, executionMs, correct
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
