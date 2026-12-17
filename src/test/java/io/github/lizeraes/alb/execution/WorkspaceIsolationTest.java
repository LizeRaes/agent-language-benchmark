package io.github.lizeraes.alb.execution;

import io.github.lizeraes.alb.catalog.LanguageSkill;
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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceIsolationTest {

    @TempDir
    Path temp;

    @Test
    void createsSpaceFreeWorkspacesAndReadsThePreviousPrivateLocation() throws Exception {
        AlbProperties properties = new AlbProperties();
        properties.setDataDir(temp.resolve("shareable data"));
        properties.setPrivateDir(temp.resolve("private data"));
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        TaskDefinition task = catalog.require("ledger-from-scratch");
        Path legacy = Files.createDirectories(properties.getPrivateDir().resolve("workspaces/previous/agent"));
        assertFalse(AlbProperties.workspacePathHasWhitespace(properties.workspacesDir()));
        properties.setWorkspacesDir(temp.resolve("workspaces"));
        WorkspaceService workspaces = new WorkspaceService(properties);
        assertEquals(legacy, workspaces.existing("previous", "agent"));
        Path agent = workspaces.createAgentWorkspace("new", task, LanguageId.JAVA);
        Path eval = workspaces.createEvalWorkspace("new", agent, task, LanguageId.JAVA);
        assertEquals(temp.resolve("workspaces").toRealPath(), agent.getParent().getParent());
        assertEquals(agent.getParent(), eval.getParent());
        assertFalse(AlbProperties.workspacePathHasWhitespace(agent));
        assertFalse(AlbProperties.workspacePathHasWhitespace(eval));
    }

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

    @Test
    void skillIsCopiedBeforeGitBaseline() throws Exception {
        AlbProperties properties = new AlbProperties();
        properties.setTasksDir(Path.of("tasks"));
        properties.setDataDir(temp);
        TaskCatalog catalog = new TaskCatalog(properties, JsonMapper.builder().build());
        TaskDefinition task = catalog.require("ledger-from-scratch");
        Path skillFile = temp.resolve("virtual-threads.md");
        Files.writeString(skillFile, "# Virtual threads\n");
        LanguageSkill skill = new LanguageSkill(LanguageId.JAVA, "virtual-threads", "Virtual threads", "", skillFile, false);
        WorkspaceService workspaces = new WorkspaceService(properties);
        Path agent = workspaces.createAgentWorkspace("run-skill", task, LanguageId.JAVA, skill);
        assertTrue(Files.isRegularFile(agent.resolve(".agents/skills/virtual-threads/SKILL.md")));
        assertTrue(Files.isRegularFile(agent.resolve(".claude/skills/virtual-threads/SKILL.md")));
        assertTrue(Files.isRegularFile(agent.resolve(".cursor/skills/virtual-threads/SKILL.md")));
    }
}
