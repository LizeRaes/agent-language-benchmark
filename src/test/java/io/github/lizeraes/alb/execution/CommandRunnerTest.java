package io.github.lizeraes.alb.execution;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandRunnerTest {

    @TempDir
    Path temp;

    @Test
    void capturesStdoutAndTimesOut() throws Exception {
        CommandRunner runner = new CommandRunner();
        Path out = temp.resolve("out.log");
        Path err = temp.resolve("err.log");
        CommandResult ok = runner.run(new CommandRequest(
                List.of("bash", "-lc", "echo hello-alb"),
                temp,
                Map.of(),
                Duration.ofSeconds(10),
                out,
                err,
                null,
                true,
                true,
                null
        ), new CancellationToken());
        assertEquals(0, ok.exitCode());
        assertTrue(Files.readString(out).contains("hello-alb"));

        CommandResult timed = runner.run(new CommandRequest(
                List.of("bash", "-lc", "sleep 5"),
                temp,
                Map.of(),
                Duration.ofMillis(200),
                temp.resolve("sleep-out.log"),
                temp.resolve("sleep-err.log"),
                null,
                true,
                true,
                null
        ), new CancellationToken());
        assertTrue(timed.timedOut());
    }

    @Test
    void pauseFreezesTheRunTimeoutClock() throws Exception {
        CommandRunner runner = new CommandRunner();
        CancellationToken token = new CancellationToken();
        token.limitDuration(Duration.ofMillis(350));
        Thread worker = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(80);
                token.pause();
                Thread.sleep(400);
                token.resume();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        CommandResult result = runner.run(new CommandRequest(
                List.of("bash", "-lc", "sleep 0.25"),
                temp,
                Map.of(),
                Duration.ofMillis(350),
                temp.resolve("pause-out.log"),
                temp.resolve("pause-err.log"),
                null,
                true,
                true,
                null
        ), token);
        worker.join();
        assertEquals(0, result.exitCode());
        assertTrue(!result.timedOut());
    }

    @Test
    void expiredRunBudgetPreventsStartingAnotherCommand() throws Exception {
        CancellationToken token = new CancellationToken();
        token.limitDuration(Duration.ZERO);
        Path marker = temp.resolve("started");
        CommandResult result = new CommandRunner().run(new CommandRequest(
                List.of("touch", marker.toString()), temp, Map.of(), Duration.ofSeconds(30),
                temp.resolve("out"), temp.resolve("err"), null, true, true, null
        ), token);
        assertTrue(result.timedOut());
        assertFalse(Files.exists(marker));
    }
}
