package io.github.lizeraes.alb.eval.perf;

import io.github.lizeraes.alb.catalog.LanguageTaskSpec;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.catalog.TaskPerformanceSpec;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.CommandRequest;
import io.github.lizeraes.alb.execution.CommandResult;
import io.github.lizeraes.alb.execution.CommandRunner;
import io.github.lizeraes.alb.experiment.PerformanceSettings;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared external harness for cross-language application benchmarks.
 * Wall time and peak RSS are sampled outside the worker so Java heap,
 * CPython ru_maxrss, and Node heapUsed are not mixed in the heatmap.
 */
@Component
public class PerformanceHarness {

    private final CommandRunner commandRunner;

    public PerformanceHarness(CommandRunner commandRunner) {
        this.commandRunner = commandRunner;
    }

    public CommandResult measure(
            TaskDefinition task,
            LanguageId language,
            Path workspace,
            Path stdoutFile,
            Path stderrFile,
            Duration timeout,
            CancellationToken cancellation,
            PerformanceSettings settings,
            TaskPerformanceSpec spec,
            String track,
            int fork,
            long seed
    ) throws IOException, InterruptedException {
        LanguageTaskSpec languageSpec = task.requireLanguage(language);
        if (languageSpec.performanceCommand() == null) {
            return null;
        }
        String command = DocumentedRuntimes.rewriteCommand(
                language.id(), track, languageSpec.performanceCommand());
        Map<String, String> env = new LinkedHashMap<>();
        if (languageSpec.env() != null) {
            env.putAll(languageSpec.env());
        }
        env.putAll(settings.harnessEnv(track, spec, fork, seed));
        env.putAll(DocumentedRuntimes.env(language.id(), track));
        env.put("ALB_PERF_RUNTIME", "optimized_runtime".equals(track) ? "optimized" : "default");
        env.put("ALB_PERF_RUNTIME_LABEL", DocumentedRuntimes.label(language.id(), track));

        RssSampler sampler = new RssSampler();
        AtomicLong pidHolder = new AtomicLong();
        CommandResult result = commandRunner.run(new CommandRequest(
                Arrays.asList("bash", "-lc", "ulimit -n 10240 2>/dev/null; " + command),
                workspace,
                env,
                timeout,
                stdoutFile,
                stderrFile,
                null,
                true,
                true,
                process -> {
                    pidHolder.set(process.pid());
                    sampler.start(process.pid());
                }
        ), cancellation);
        long peakRss = sampler.stop();
        appendHarnessLine(
                stdoutFile,
                track,
                DocumentedRuntimes.label(language.id(), track),
                fork,
                result,
                peakRss,
                pidHolder.get()
        );
        return result;
    }

    private static void appendHarnessLine(
            Path stdoutFile,
            String track,
            String runtimeLabel,
            int fork,
            CommandResult result,
            long peakRss,
            long pid
    ) throws IOException {
        Files.createDirectories(stdoutFile.getParent());
        String line = String.format(
                "{\"source\":\"harness\",\"track\":\"%s\",\"runtime_label\":\"%s\",\"fork\":%d,\"pid\":%d,\"wall_ms\":%d,\"peak_rss_bytes\":%d,\"exit_code\":%d,\"timed_out\":%s,\"cancelled\":%s}%n",
                json(track),
                json(runtimeLabel),
                fork,
                pid,
                result.duration().toMillis(),
                peakRss,
                result.exitCode(),
                result.timedOut(),
                result.cancelled()
        );
        Files.writeString(stdoutFile, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static String json(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
