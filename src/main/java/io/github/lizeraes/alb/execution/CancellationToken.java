package io.github.lizeraes.alb.execution;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class CancellationToken {

    private final CancellationToken parent;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicBoolean timedOut = new AtomicBoolean(false);
    private final AtomicBoolean paused = new AtomicBoolean(false);
    private final AtomicLong pausedNanos = new AtomicLong();
    private volatile Instant pauseStarted;
    private volatile RunBudget budget;
    private volatile Process process;

    public CancellationToken() {
        this(null);
    }

    public CancellationToken(CancellationToken parent) {
        this.parent = parent;
    }

    public void cancel() {
        cancelled.set(true);
    }

    public void timeout() {
        timedOut.set(true);
    }

    public void limitDuration(Duration duration) {
        budget = new RunBudget(Instant.now().plus(duration), pausedDuration());
    }

    public void clearDurationLimit() {
        budget = null;
    }

    public void pause() {
        if (paused.compareAndSet(false, true)) {
            pauseStarted = Instant.now();
        }
    }

    public void resume() {
        if (paused.compareAndSet(true, false)) {
            Instant started = pauseStarted;
            pauseStarted = null;
            if (started != null) {
                pausedNanos.addAndGet(Duration.between(started, Instant.now()).toNanos());
            }
        }
    }

    public boolean isCancelled() {
        return cancelled.get() || (parent != null && parent.isCancelled());
    }

    public boolean isTimedOut() {
        RunBudget limit = budget;
        return timedOut.get() || (limit != null
                && !Instant.now().minus(pausedDuration().minus(limit.pausedAtStart())).isBefore(limit.deadline()))
                || (parent != null && parent.isTimedOut());
    }

    public boolean isPaused() {
        return paused.get() || (parent != null && parent.isPaused());
    }

    public boolean isStopped() {
        return isCancelled() || isTimedOut();
    }

    public Duration pausedDuration() {
        long nanos = pausedNanos.get();
        Instant started = pauseStarted;
        if (started != null) {
            nanos += Duration.between(started, Instant.now()).toNanos();
        }
        if (parent != null) {
            nanos += parent.pausedDuration().toNanos();
        }
        return Duration.ofNanos(Math.max(0, nanos));
    }

    public synchronized void attachProcess(Process next) {
        this.process = next;
    }

    public synchronized Process process() {
        return process;
    }

    public void throwIfCancelled() {
        if (isCancelled()) {
            throw new RunCancelledException("Run cancelled");
        }
    }

    private record RunBudget(Instant deadline, Duration pausedAtStart) {}

    static void stopProcessTree(Process process) {
        signalTree(process, true);
    }

    static void resumeProcessTree(Process process) {
        signalTree(process, false);
    }

    private static void signalTree(Process process, boolean stop) {
        if (process == null || !process.isAlive()) {
            return;
        }
        ProcessHandle handle = process.toHandle();
        List<ProcessHandle> all = new ArrayList<>();
        handle.descendants().forEach(all::add);
        all.add(handle);
        if (stop) {
            for (int i = all.size() - 1; i >= 0; i--) {
                signal(all.get(i), true);
            }
        } else {
            for (ProcessHandle child : all) {
                signal(child, false);
            }
        }
    }

    private static void signal(ProcessHandle handle, boolean stop) {
        if (!handle.isAlive()) {
            return;
        }
        try {
            new ProcessBuilder("/bin/kill", stop ? "-STOP" : "-CONT", Long.toString(handle.pid()))
                    .redirectErrorStream(true)
                    .start()
                    .waitFor(2, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // best-effort; CommandRunner still honors the pause flag
        }
    }
}
