package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.execution.CommandRunner;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AgentGuideTest {

    @Test
    void everyAdapterExposesInstallAndEnvHints() {
        CommandRunner runner = new CommandRunner();
        JsonMapper json = JsonMapper.builder().build();
        List<AgentAdapter> adapters = List.of(
                new CursorAgentAdapter(runner, json),
                new ClaudeCodeAdapter(runner, json),
                new CodexAgentAdapter(runner, json),
                new GeminiCliAdapter(runner, json)
        );
        for (AgentAdapter adapter : adapters) {
            AgentGuide guide = adapter.probe().guide();
            assertNotNull(guide, adapter.id().id());
            assertFalse(guide.installCommands().isEmpty(), adapter.id().id());
            assertFalse(guide.envVars().isEmpty(), adapter.id().id());
            assertNotNull(guide.envFileSnippet(), adapter.id().id());
        }
    }
}
