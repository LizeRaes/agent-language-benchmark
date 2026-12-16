package io.github.lizeraes.alb.eval;

import io.github.lizeraes.alb.catalog.LanguageTaskSpec;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.CommandRequest;
import io.github.lizeraes.alb.execution.CommandResult;
import io.github.lizeraes.alb.execution.CommandRunner;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
public class AcceptanceEvaluator {

    private final CommandRunner commandRunner;

    public AcceptanceEvaluator(CommandRunner commandRunner) {
        this.commandRunner = commandRunner;
    }

    public EvaluationResult evaluate(
            TaskDefinition task,
            LanguageId language,
            Path workspace,
            Path stdoutFile,
            Path stderrFile,
            Duration timeout,
            CancellationToken cancellation
    ) throws IOException, InterruptedException {
        LanguageTaskSpec spec = task.requireLanguage(language);
        if (spec.setupCommand() != null) {
            CommandResult setup = runShell(spec.setupCommand(), workspace, stdoutFile, stderrFile, timeout, cancellation, spec.env());
            if (!setup.succeeded()) {
                return EvaluationResult.infrastructure("Language setup failed with exit code " + setup.exitCode(), setup, TestTotals.empty(), false);
            }
        }
        boolean buildSuccess = true;
        CommandResult build = null;
        if (spec.buildCommand() != null) {
            build = runShell(spec.buildCommand(), workspace, stdoutFile, stderrFile, timeout, cancellation, spec.env());
            buildSuccess = build.succeeded();
        }
        CommandResult tests = runShell(spec.testCommand(), workspace, stdoutFile, stderrFile, timeout, cancellation, spec.env());
        TestTotals totals = TestReportParser.parse(stdoutFile, stderrFile, workspace);
        boolean success = buildSuccess && tests.succeeded() && (totals.parsed() ? totals.allPassed() : tests.exitCode() == 0);
        String error = success ? null : "Acceptance tests did not pass";
        return new EvaluationResult(success, false, error, build, tests, totals, buildSuccess);
    }

    public CommandResult runPerformance(
            TaskDefinition task,
            LanguageId language,
            Path workspace,
            Path stdoutFile,
            Path stderrFile,
            Duration timeout,
            CancellationToken cancellation
    ) throws IOException, InterruptedException {
        return runPerformance(task, language, workspace, stdoutFile, stderrFile, timeout, cancellation, Map.of());
    }

    public CommandResult runPerformance(
            TaskDefinition task,
            LanguageId language,
            Path workspace,
            Path stdoutFile,
            Path stderrFile,
            Duration timeout,
            CancellationToken cancellation,
            Map<String, String> extraEnv
    ) throws IOException, InterruptedException {
        LanguageTaskSpec spec = task.requireLanguage(language);
        if (spec.performanceCommand() == null) {
            return null;
        }
        Map<String, String> env = new java.util.LinkedHashMap<>();
        if (spec.env() != null) {
            env.putAll(spec.env());
        }
        if (extraEnv != null) {
            env.putAll(extraEnv);
        }
        return runShell(spec.performanceCommand(), workspace, stdoutFile, stderrFile, timeout, cancellation, env);
    }

    private CommandResult runShell(
            String command,
            Path workspace,
            Path stdoutFile,
            Path stderrFile,
            Duration timeout,
            CancellationToken cancellation,
            Map<String, String> extraEnv
    ) throws IOException, InterruptedException {
        // The evaluator inherits the measured runtime PATH, without reloading user login scripts.
        List<String> shell = List.of("bash", "-c", command);
        return commandRunner.run(new CommandRequest(
                shell,
                workspace,
                extraEnv,
                timeout,
                stdoutFile,
                stderrFile,
                null,
                true,
                true,
                null
        ), cancellation);
    }

    public record EvaluationResult(
            boolean success,
            boolean infrastructureFailure,
            String error,
            CommandResult build,
            CommandResult tests,
            TestTotals totals,
            boolean buildSuccess
    ) {
        static EvaluationResult infrastructure(String error, CommandResult command, TestTotals totals, boolean buildSuccess) {
            return new EvaluationResult(false, true, error, command, command, totals, buildSuccess);
        }
    }
}
