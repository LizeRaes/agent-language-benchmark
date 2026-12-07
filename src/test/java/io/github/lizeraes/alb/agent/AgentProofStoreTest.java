package io.github.lizeraes.alb.agent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentProofStoreTest {

    @Test
    void livePassSurvivesReload(@TempDir Path dir) {
        JsonMapper mapper = JsonMapper.builder().build();
        Path file = dir.resolve("agent-proofs.json");
        AgentProofStore first = AgentProofStore.onDisk(file, mapper);
        first.rememberLivePass("codex");
        AgentProofStore second = AgentProofStore.onDisk(file, mapper);
        assertTrue(second.validated("codex"));
        assertEquals(AgentProofStore.LIVE_TEST_MESSAGE, second.readyMessage("codex"));
    }
}
