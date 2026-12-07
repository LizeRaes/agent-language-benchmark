package io.alb.aggregator;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

public final class Bench {
    public static void main(String[] args) {
        int warmup = envInt("ALB_PERF_WARMUP", 5);
        int iters = Math.max(1, envInt("ALB_PERF_ITERS", 100));
        int rawWorkload = envInt("ALB_PERF_WORKLOAD", 512);
        int workload = Math.min(2_000, Math.max(32, rawWorkload <= 10_000 ? rawWorkload : 512));
        String runtime = env("ALB_PERF_RUNTIME", "default");
        String track = env("ALB_PERF_TRACK", "out_of_the_box");
        int concurrency = envInt("ALB_PERF_CONCURRENCY", 256);

        List<String> ids = new ArrayList<>(workload);
        for (int i = 0; i < workload; i++) {
            ids.add("s" + i);
        }
        Backend backend = id -> {
            LockSupport.parkNanos(50_000L);
            return "v-" + id;
        };
        ServiceAggregator aggregator = new ServiceAggregator(backend);
        GatherOptions options = new GatherOptions(30_000, concurrency);

        long start = System.nanoTime();
        aggregator.gather(ids.subList(0, Math.min(8, ids.size())), options);
        long startupMs = (System.nanoTime() - start) / 1_000_000L;

        for (int i = 0; i < warmup; i++) {
            aggregator.gather(ids, options);
        }

        List<Long> samples = new ArrayList<>(iters);
        long cpuStart = ManagementFactory.getThreadMXBean().isCurrentThreadCpuTimeSupported()
                ? ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime()
                : 0;
        long runStart = System.nanoTime();
        int cancelled = 0;
        for (int i = 0; i < iters; i++) {
            long s = System.nanoTime();
            List<GatherResult> results = aggregator.gather(ids, options);
            samples.add((System.nanoTime() - s) / 1_000_000L);
            for (GatherResult result : results) {
                if (result.cancelled) {
                    cancelled++;
                }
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
                "{\"runtime\":\"%s\",\"track\":\"%s\",\"startup_ms\":%d,\"cold_start_ms\":%d,\"warm_latency_ms\":%d,\"p50_ms\":%d,\"p95_ms\":%d,\"p99_ms\":%d,\"throughput_ops\":%.4f,\"peak_memory_bytes\":%d,\"cpu_time_ms\":%d,\"execution_ms\":%d,\"cancelled_ok\":%s}%n",
                runtime, track, startupMs, startupMs, p50, p50, p95, p99, ops, memory, cpuMs, executionMs, cancelled == 0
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
