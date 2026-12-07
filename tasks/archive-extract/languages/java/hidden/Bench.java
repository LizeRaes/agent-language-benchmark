package io.alb.archive;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class Bench {
    public static void main(String[] args) throws Exception {
        int warmup = envInt("ALB_PERF_WARMUP", 3);
        int iters = Math.max(1, envInt("ALB_PERF_ITERS", 10));
        Path dir = Files.createTempDirectory("alb-archive-bench");
        Path zip = dir.resolve("pack.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            byte[] payload = "abcdefghijklmnopqrstuvwxyz".repeat(40).getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < 20; i++) {
                out.putNextEntry(new ZipEntry("n" + i + ".txt"));
                out.write(payload);
                out.closeEntry();
            }
        }
        ArchiveExtractor extractor = new ArchiveExtractor();
        for (int i = 0; i < warmup; i++) {
            Path dest = Files.createDirectory(dir.resolve("w" + i));
            extractor.extract(zip, dest);
        }
        List<Long> samples = new ArrayList<>(iters);
        long runStart = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            Path dest = Files.createDirectory(dir.resolve("m" + i));
            long s = System.nanoTime();
            extractor.extract(zip, dest);
            samples.add((System.nanoTime() - s) / 1_000_000L);
        }
        long executionMs = (System.nanoTime() - runStart) / 1_000_000L;
        Collections.sort(samples);
        int n = samples.size();
        System.out.printf(
                "{\"runtime\":\"%s\",\"track\":\"%s\",\"p50_ms\":%d,\"p95_ms\":%d,\"p99_ms\":%d,\"throughput_ops\":%.4f,\"execution_ms\":%d}%n",
                env("ALB_PERF_RUNTIME", "default"),
                env("ALB_PERF_TRACK", "out_of_the_box"),
                samples.get((int) Math.floor(0.50 * (n - 1))),
                samples.get((int) Math.floor(0.95 * (n - 1))),
                samples.get((int) Math.floor(0.99 * (n - 1))),
                executionMs == 0 ? (double) iters : (iters * 1000.0) / executionMs,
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

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
