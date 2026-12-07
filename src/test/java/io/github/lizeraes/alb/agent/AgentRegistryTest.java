package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.AgentReadiness;
import io.github.lizeraes.alb.execution.CancellationToken;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class AgentRegistryTest {

    @TempDir
    Path dataDir;

    @Test
    void pathPresenceNeverClaimsValidated() {
        AgentStatus status = registry(StubAdapter.installed()).probeAll().getFirst();
        assertEquals(AgentReadiness.INSTALLED, status.readiness());
        assertNotEquals(AgentReadiness.READY, status.readiness());
    }

    @Test
    void liveAuthFailureBecomesAuthRequired() {
        AgentRegistry registry = registry(StubAdapter.installed());
        registry.rememberTest(new AgentTestResult(
                AgentId.CURSOR.id(),
                false,
                "auth_required",
                "The CLI ran but authentication or billing failed. Sign in or set the API key, then retry.",
                "Error: Authentication required. Please run 'agent login' first, or set CURSOR_API_KEY",
                1,
                120
        ));
        assertEquals(AgentReadiness.AUTH_REQUIRED, registry.probeAll().getFirst().readiness());
    }

    @Test
    void liveTestPassValidates() {
        AgentRegistry registry = registry(StubAdapter.installed());
        registry.rememberTest(new AgentTestResult(
                AgentId.CURSOR.id(),
                true,
                "passed",
                "Live call succeeded.",
                "pong",
                0,
                80
        ));
        assertEquals(AgentReadiness.READY, registry.probeAll().getFirst().readiness());
    }

    @Test
    void fileHeuristicIsNotValidation() {
        assertEquals(AgentReadiness.INSTALLED, registry(StubAdapter.readyFromHeuristic()).probeAll().getFirst().readiness());
    }

    @Test
    void successfulRunValidates() {
        AgentRegistry registry = registry(StubAdapter.installed());
        registry.markValidatedForTest(AgentId.CURSOR.id());
        AgentStatus status = registry.probeAll().getFirst();
        assertEquals(AgentReadiness.READY, status.readiness());
        assertEquals(AgentProofStore.SUCCESSFUL_RUN_MESSAGE, status.message());
    }

    @Test
    void onceValidatedStaysValidated() {
        AgentRegistry registry = registry(StubAdapter.installed());
        registry.rememberTest(new AgentTestResult(
                AgentId.CURSOR.id(),
                true,
                "passed",
                "Live call succeeded.",
                "pong",
                0,
                80
        ));
        registry.rememberTest(new AgentTestResult(
                AgentId.CURSOR.id(),
                false,
                "auth_required",
                "The CLI ran but authentication or billing failed.",
                "Error: Authentication required.",
                1,
                40
        ));
        assertEquals(AgentReadiness.READY, registry.probeAll().getFirst().readiness());
    }

    private AgentRegistry registry(AgentAdapter adapter) {
        AlbProperties properties = new AlbProperties();
        properties.setDataDir(dataDir);
        return new AgentRegistry(List.of(adapter), properties, JsonMapper.builder().build(), null);
    }

    private static final class StubAdapter implements AgentAdapter {
        private final AgentStatus canned;

        private StubAdapter(AgentStatus canned) {
            this.canned = canned;
        }

        static StubAdapter installed() {
            return new StubAdapter(status(AgentReadiness.INSTALLED, "CLI found on PATH."));
        }

        static StubAdapter readyFromHeuristic() {
            return new StubAdapter(status(AgentReadiness.READY, "CLI found on PATH and looks authenticated."));
        }

        private static AgentStatus status(AgentReadiness readiness, String message) {
            return new AgentStatus(
                    AgentId.CURSOR,
                    AgentId.CURSOR.displayName(),
                    readiness,
                    "/Users/lize/.local/bin/agent",
                    "1.0",
                    "CURSOR_API_KEY",
                    message,
                    "run agent login",
                    List.of(),
                    List.of(),
                    null
            );
        }

        @Override
        public AgentId id() {
            return AgentId.CURSOR;
        }

        @Override
        public AgentStatus probe() {
            return canned;
        }

        @Override
        public AgentStatus quickProbe() {
            return canned;
        }

        @Override
        public List<String> suggestedModels() {
            return List.of();
        }

        @Override
        public List<String> bundledTools() {
            return List.of();
        }

        @Override
        public AgentExecutionResult execute(AgentExecutionRequest request, CancellationToken cancellation) {
            throw new UnsupportedOperationException();
        }

        @Override
        public AgentTestResult smokeTest(Path dataDir) {
            throw new UnsupportedOperationException();
        }
    }
}
