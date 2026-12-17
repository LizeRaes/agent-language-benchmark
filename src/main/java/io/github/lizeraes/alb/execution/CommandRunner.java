package io.github.lizeraes.alb.execution;

import io.github.lizeraes.alb.security.SecretRedactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Component
public class CommandRunner {

    private static final Logger log = LoggerFactory.getLogger(CommandRunner.class);

    public CommandResult run(CommandRequest request, CancellationToken cancellation) throws IOException, InterruptedException {
        Files.createDirectories(request.stdoutFile().getParent());
        Files.createDirectories(request.stderrFile().getParent());
        ProcessBuilder builder = new ProcessBuilder(request.command());
        builder.directory(request.workingDirectory().toFile());
        Map<String, String> env = builder.environment();
        if (request.stripSecrets()) {
            for (String key : SecretRedactor.secretEnvKeys()) {
                env.remove(key);
            }
        }
        env.putAll(request.extraEnv());
        if (cancellation != null && cancellation.isStopped()) {
            boolean cancelled = cancellation.isCancelled();
            return new CommandResult(-1, Duration.ZERO, !cancelled, cancelled);
        }
        Process process = builder.start();
        if (request.processObserver() != null) {
            request.processObserver().accept(process);
        }
        if (cancellation != null) {
            cancellation.attachProcess(process);
        }
        closeQuietly(process.getOutputStream());
        Instant started = Instant.now();
        Thread stdoutThread = startPump(process.getInputStream(), request.stdoutFile(), request.stdoutLineConsumer());
        Thread stderrThread = startPump(process.getErrorStream(), request.stderrFile(), null);
        try {
            WaitOutcome outcome = waitFor(process, request.timeout(), cancellation);
            if (outcome != WaitOutcome.FINISHED) {
                CancellationToken.resumeProcessTree(process);
                process.destroy();
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    process.waitFor(5, TimeUnit.SECONDS);
                }
                boolean cancelled = outcome == WaitOutcome.CANCELLED
                        || (cancellation != null && cancellation.isCancelled());
                return new CommandResult(
                        process.exitValue(),
                        Duration.between(started, Instant.now()),
                        !cancelled,
                        cancelled
                );
            }
            return new CommandResult(
                    process.exitValue(),
                    Duration.between(started, Instant.now()),
                    false,
                    cancellation != null && cancellation.isCancelled()
            );
        } finally {
            stdoutThread.join(2_000);
            stderrThread.join(2_000);
        }
    }

    private WaitOutcome waitFor(Process process, Duration timeout, CancellationToken cancellation) throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        boolean processStopped = false;
        Instant pauseBegan = null;
        while (true) {
            if (cancellation != null && cancellation.isCancelled()) {
                if (processStopped) {
                    CancellationToken.resumeProcessTree(process);
                }
                return WaitOutcome.CANCELLED;
            }
            if (cancellation != null && cancellation.isTimedOut()) {
                if (processStopped) {
                    CancellationToken.resumeProcessTree(process);
                }
                return WaitOutcome.TIMED_OUT;
            }
            boolean paused = cancellation != null && cancellation.isPaused();
            if (paused) {
                if (!processStopped) {
                    CancellationToken.stopProcessTree(process);
                    processStopped = true;
                    pauseBegan = Instant.now();
                }
                Thread.sleep(200);
                continue;
            }
            if (processStopped) {
                CancellationToken.resumeProcessTree(process);
                processStopped = false;
                if (pauseBegan != null) {
                    deadline = deadline.plus(Duration.between(pauseBegan, Instant.now()));
                    pauseBegan = null;
                }
            }
            if (Instant.now().isAfter(deadline)) {
                return process.waitFor(1, TimeUnit.MILLISECONDS) ? WaitOutcome.FINISHED : WaitOutcome.TIMED_OUT;
            }
            if (process.waitFor(200, TimeUnit.MILLISECONDS)) {
                return WaitOutcome.FINISHED;
            }
        }
    }

    private Thread startPump(InputStream stream, Path file, java.util.function.Consumer<String> lineConsumer) {
        Thread thread = Thread.ofVirtual().start(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                 var writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                SecretRedactor.Stream redactor = new SecretRedactor.Stream();
                String line;
                while ((line = reader.readLine()) != null) {
                    String output = redactor.redactLine(line);
                    writer.write(output);
                    writer.newLine();
                    writer.flush();
                    if (lineConsumer != null) {
                        lineConsumer.accept(output);
                    }
                }
            } catch (IOException e) {
                log.debug("Stream pump ended: {}", e.toString());
            }
        });
        return thread;
    }

    private void closeQuietly(OutputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // best-effort close of unused stdin
        }
    }

    private enum WaitOutcome {
        FINISHED, CANCELLED, TIMED_OUT
    }
}
