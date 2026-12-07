package io.github.lizeraes.alb.eval.perf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

final class RssSampler {

    private final AtomicLong peakBytes = new AtomicLong();
    private volatile boolean stop;
    private Thread thread;

    void start(long pid) {
        stop = false;
        sample(pid);
        thread = Thread.ofVirtual().start(() -> {
            while (!stop) {
                sample(pid);
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        });
    }

    long stop() {
        stop = true;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return peakBytes.get();
    }

    private void sample(long pid) {
        long bytes = readRss(pid);
        if (bytes > 0) {
            peakBytes.accumulateAndGet(bytes, Math::max);
        }
    }

    static long readRss(long pid) {
        Path linux = Path.of("/proc", String.valueOf(pid), "status");
        if (Files.isRegularFile(linux)) {
            try {
                for (String line : Files.readAllLines(linux)) {
                    if (line.startsWith("VmRSS:")) {
                        String[] parts = line.split("\\s+");
                        if (parts.length >= 2) {
                            return Long.parseLong(parts[1]) * 1024L;
                        }
                    }
                }
            } catch (Exception ignored) {
                return 0;
            }
        }
        try {
            Process process = new ProcessBuilder("ps", "-o", "rss=", "-p", String.valueOf(pid))
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes()).trim();
            process.waitFor();
            if (output.isBlank()) {
                return 0;
            }
            return Long.parseLong(output.split("\\s+")[0]) * 1024L;
        } catch (Exception e) {
            return 0;
        }
    }
}
