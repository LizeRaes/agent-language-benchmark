package io.github.lizeraes.alb.execution;

import io.github.lizeraes.alb.catalog.TaskCatalog;
import io.github.lizeraes.alb.catalog.TaskDefinition;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceIsolationTest {

    @TempDir
    Path temp;

    @Test
    void hiddenTestsAreAbsentFromAgentWorkspaceAndPresentInEvalCopy() throws Exception {
        AlbProperties properties = new AlbProperties();
        properties.setTasksDir(Path.of("tasks"));
        properties.setDataDir(temp);
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        TaskDefinition task = catalog.require("ledger-from-scratch");
        WorkspaceService workspaces = new WorkspaceService(properties);
        Path agent = workspaces.createAgentWorkspace("run-a", task, LanguageId.PYTHON);
        assertFalse(workspaces.workspaceContainsHiddenTests(agent, task, LanguageId.PYTHON));
        assertFalse(Files.exists(agent.resolve("tests/test_hidden.py")));
        Path eval = workspaces.createEvalWorkspace("run-a", agent, task, LanguageId.PYTHON);
        assertTrue(Files.exists(eval.resolve("tests/test_hidden.py")));
    }
}
