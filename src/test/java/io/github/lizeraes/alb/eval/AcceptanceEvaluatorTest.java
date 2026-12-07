package io.github.lizeraes.alb.eval;

import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.CommandRunner;
import io.github.lizeraes.alb.execution.WorkspaceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AcceptanceEvaluatorTest {

    @TempDir
    Path temp;

    @Test
    void knownGoodPythonSolutionPassesHiddenTestsAndStubFails() throws Exception {
        AlbProperties properties = new AlbProperties();
        properties.setTasksDir(Path.of("tasks"));
        properties.setDataDir(temp);
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        TaskDefinition task = catalog.require("ledger-from-scratch");
        WorkspaceService workspaces = new WorkspaceService(properties);
        AcceptanceEvaluator evaluator = new AcceptanceEvaluator(new CommandRunner());

        Path failingAgent = workspaces.createAgentWorkspace("fail", task, LanguageId.PYTHON);
        Path failingEval = workspaces.createEvalWorkspace("fail", failingAgent, task, LanguageId.PYTHON);
        AcceptanceEvaluator.EvaluationResult failing = evaluator.evaluate(
                task, LanguageId.PYTHON, failingEval,
                temp.resolve("fail-out.log"), temp.resolve("fail-err.log"),
                Duration.ofMinutes(2), new CancellationToken());
        assertFalse(failing.success());

        Path passingAgent = workspaces.createAgentWorkspace("pass", task, LanguageId.PYTHON);
        Path good = Path.of("src/test/resources/fixtures/python-ledger-good.py");
        Files.copy(good, passingAgent.resolve("ledger/account_ledger.py"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Path passingEval = workspaces.createEvalWorkspace("pass", passingAgent, task, LanguageId.PYTHON);
        AcceptanceEvaluator.EvaluationResult passing = evaluator.evaluate(
                task, LanguageId.PYTHON, passingEval,
                temp.resolve("pass-out.log"), temp.resolve("pass-err.log"),
                Duration.ofMinutes(2), new CancellationToken());
        assertTrue(passing.success(), () -> "expected pass, error=" + passing.error());
        assertTrue(passing.totals().parsed());
        assertTrue(passing.totals().allPassed());
    }

    @Test
    void typescriptEvalUsesFileGlobInsteadOfADirectoryModule() throws Exception {
        AlbProperties properties = new AlbProperties();
        properties.setTasksDir(Path.of("tasks"));
        properties.setDataDir(temp);
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        TaskDefinition task = catalog.require("unit-converter-bug-fix");
        WorkspaceService workspaces = new WorkspaceService(properties);
        AcceptanceEvaluator evaluator = new AcceptanceEvaluator(new CommandRunner());
        Path agent = workspaces.createAgentWorkspace("ts", task, LanguageId.TYPESCRIPT);
        Path eval = workspaces.createEvalWorkspace("ts", agent, task, LanguageId.TYPESCRIPT);
        Path out = temp.resolve("ts-out.log");
        Path err = temp.resolve("ts-err.log");
        AcceptanceEvaluator.EvaluationResult result = evaluator.evaluate(
                task, LanguageId.TYPESCRIPT, eval, out, err, Duration.ofMinutes(2), new CancellationToken());
        String logs = Files.readString(out) + "\n" + Files.readString(err);
        assertFalse(logs.contains("ERR_MODULE_NOT_FOUND"), () -> logs);
        assertFalse(logs.contains("Cannot find module"), () -> logs);
        assertTrue(result.totals().total() > 0 || logs.contains("pass") || logs.contains("# tests"), () -> logs);
    }
}
