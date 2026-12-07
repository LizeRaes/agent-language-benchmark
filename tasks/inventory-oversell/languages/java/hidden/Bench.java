package io.alb.inventory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

public final class Bench {
    public static void main(String[] args) throws Exception {
        int warmup = envInt("ALB_PERF_WARMUP", 8);
        int iters = Math.max(1, envInt("ALB_PERF_ITERS", 40));
        int workers = Math.max(2, envInt("ALB_PERF_CONCURRENCY", 32));
        int stock = 512;
        Inventory inventory = new Inventory();
        inventory.stock("hot", 10_000_000);
        for (int i = 0; i < warmup; i++) {
            runOnce(inventory, workers, stock);
        }
        List<Long> samples = new ArrayList<>(iters);
        long runStart = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            Inventory inv = new Inventory();
            inv.stock("hot", stock);
            long s = System.nanoTime();
            runOnce(inv, workers, stock);
            samples.add((System.nanoTime() - s) / 1_000_000L);
        }
        long executionMs = (System.nanoTime() - runStart) / 1_000_000L;
        Collections.sort(samples);
        int n = samples.size();
        long p50 = samples.get((int) Math.floor(0.50 * (n - 1)));
        long p95 = samples.get((int) Math.floor(0.95 * (n - 1)));
        long p99 = samples.get((int) Math.floor(0.99 * (n - 1)));
        double ops = executionMs == 0 ? (double) iters * stock : (iters * (double) stock * 1000.0) / executionMs;
        System.out.printf(
                "{\"runtime\":\"%s\",\"track\":\"%s\",\"p50_ms\":%d,\"p95_ms\":%d,\"p99_ms\":%d,\"throughput_ops\":%.4f,\"execution_ms\":%d}%n",
                env("ALB_PERF_RUNTIME", "default"),
                env("ALB_PERF_TRACK", "out_of_the_box"),
                p50, p95, p99, ops, executionMs
        );
    }

    private static void runOnce(Inventory inventory, int workers, int stock) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < stock; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                if (inventory.reserve("hot", 1)) {
                    ok.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();
        if (ok.get() != stock) {
            throw new IllegalStateException("oversell or undersell: " + ok.get());
        }
    }

    private static int envInt(String key, int fallback) {
        try {
            String value = System.getenv(key);
            return value == null || value.isBlank() ? fallback : Integer.parseInt(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
