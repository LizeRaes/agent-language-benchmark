package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.execution.CommandRunner;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class CodexAgentAdapterTest {

    @Test
    void probeReportsAConcreteReadinessState() {
        CodexAgentAdapter adapter = new CodexAgentAdapter(new CommandRunner(), JsonMapper.builder().build());
        assertEquals(AgentId.CODEX, adapter.id());
        AgentStatus status = adapter.probe();
        assertNotNull(status.readiness());
        assertFalse(status.setupInstructions().isBlank());
        assertNotNull(status.guide());
        assertFalse(status.guide().installCommands().isEmpty());
    }
}
