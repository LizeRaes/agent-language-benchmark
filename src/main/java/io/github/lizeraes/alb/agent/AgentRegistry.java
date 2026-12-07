package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.AgentReadiness;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AgentRegistry {

    private final Map<AgentId, AgentAdapter> adapters = new EnumMap<>(AgentId.class);
    private final ConcurrentHashMap<String, AgentTestResult> lastTests = new ConcurrentHashMap<>();
    private final AgentProofStore proofs;
    private final RunRepository runs;

    public AgentRegistry(
            List<AgentAdapter> adapterList,
            AlbProperties properties,
            JsonMapper jsonMapper,
            RunRepository runs
    ) {
        this.proofs = new AgentProofStore(properties, jsonMapper, runs);
        this.runs = runs;
        for (AgentAdapter adapter : adapterList) {
            adapters.put(adapter.id(), adapter);
        }
    }

    public AgentAdapter require(AgentId id) {
        AgentAdapter adapter = adapters.get(id);
        if (adapter == null) {
            throw new IllegalArgumentException("No adapter registered for " + id.id());
        }
        return adapter;
    }

    public List<AgentStatus> probeAll() {
        return adapters.values().stream().map(adapter -> applyLastTest(adapter.quickProbe())).toList();
    }

    public List<AgentStatus> probeAllFull() {
        return adapters.values().stream().map(adapter -> applyLastTest(adapter.probe())).toList();
    }

    public AgentStatus statusOf(AgentAdapter adapter) {
        return applyLastTest(adapter.quickProbe());
    }

    public AgentTestResult smokeTest(AgentId id, Path dataDir) {
        AgentTestResult result = require(id).smokeTest(dataDir);
        rememberTest(result);
        return result;
    }

    void rememberTest(AgentTestResult result) {
        lastTests.put(result.agent(), result);
        if (result.ok()) {
            proofs.rememberLivePass(result.agent());
        }
    }

    void markValidatedForTest(String agentId) {
        proofs.rememberSuccessfulRun(agentId);
    }

    AgentStatus applyLastTest(AgentStatus base) {
        if (base.readiness() == AgentReadiness.NOT_INSTALLED || base.readiness() == AgentReadiness.UNSUPPORTED) {
            return base;
        }
        String agentId = base.agent().id();
        AgentTestResult test = lastTests.get(agentId);
        if (test != null && test.ok()) {
            proofs.rememberLivePass(agentId);
            return base.withReadiness(AgentReadiness.READY, AgentProofStore.LIVE_TEST_MESSAGE);
        }
        if (validated(agentId)) {
            return base.withReadiness(AgentReadiness.READY, proofs.readyMessage(agentId));
        }
        if (test == null) {
            if (base.readiness() == AgentReadiness.READY) {
                return base.withReadiness(
                        AgentReadiness.INSTALLED,
                        "CLI is installed. Click Live test to validate, or launch a run."
                );
            }
            return base;
        }
        if ("auth_required".equals(test.outcome()) || looksLikeAuthFailure(test)) {
            return base.withReadiness(AgentReadiness.AUTH_REQUIRED, test.message());
        }
        if ("not_installed".equals(test.outcome())) {
            return base.withReadiness(AgentReadiness.NOT_INSTALLED, test.message());
        }
        return base.withReadiness(AgentReadiness.UNSUPPORTED, test.message());
    }

    private boolean validated(String agentId) {
        if (proofs.validated(agentId)) {
            return true;
        }
        return runs != null && runs.agentHasSuccessfulRun(agentId);
    }

    private static boolean looksLikeAuthFailure(AgentTestResult test) {
        String haystack = ((test.message() == null ? "" : test.message()) + "\n" + (test.output() == null ? "" : test.output()))
                .toLowerCase();
        return haystack.contains("authentication")
                || haystack.contains("not logged in")
                || haystack.contains("unauthorized")
                || haystack.contains("api key")
                || haystack.contains("agent login");
    }
}
