package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.persistence.RunRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An agent is validated once a Live test passes, or once a batch run succeeds.
 * That sticks across restarts.
 */
public class AgentProofStore {

    static final String LIVE_TEST_MESSAGE = "Validated — Live test passed.";
    static final String SUCCESSFUL_RUN_MESSAGE = "Validated — a batch run succeeded.";

    private final Path file;
    private final JsonMapper jsonMapper;
    private final RunRepository runs;
    private final Set<String> livePasses = ConcurrentHashMap.newKeySet();
    private final Set<String> extraSuccessfulRuns = ConcurrentHashMap.newKeySet();

    public AgentProofStore(AlbProperties properties, JsonMapper jsonMapper, RunRepository runs) {
        this(properties.getPrivateDir().resolve("agent-proofs.json"), jsonMapper, runs);
    }

    private AgentProofStore(Path file, JsonMapper jsonMapper, RunRepository runs) {
        this.file = file;
        this.jsonMapper = jsonMapper;
        this.runs = runs;
        load();
    }

    private AgentProofStore(boolean unused) {
        this.file = null;
        this.jsonMapper = null;
        this.runs = null;
    }

    static AgentProofStore memory() {
        return new AgentProofStore(true);
    }

    static AgentProofStore onDisk(Path file, JsonMapper jsonMapper) {
        return new AgentProofStore(file, jsonMapper, null);
    }

    public boolean validated(String agentId) {
        if (agentId == null || agentId.isBlank()) {
            return false;
        }
        if (livePasses.contains(agentId) || extraSuccessfulRuns.contains(agentId)) {
            return true;
        }
        return runs != null && runs.agentHasSuccessfulRun(agentId);
    }

    public String readyMessage(String agentId) {
        if (livePasses.contains(agentId)) {
            return LIVE_TEST_MESSAGE;
        }
        return SUCCESSFUL_RUN_MESSAGE;
    }

    public void rememberLivePass(String agentId) {
        if (agentId == null || agentId.isBlank()) {
            return;
        }
        livePasses.add(agentId);
        save();
    }

    public void rememberSuccessfulRun(String agentId) {
        if (agentId == null || agentId.isBlank()) {
            return;
        }
        extraSuccessfulRuns.add(agentId);
    }

    private synchronized void load() {
        livePasses.clear();
        if (file == null || jsonMapper == null || !Files.isRegularFile(file)) {
            return;
        }
        try {
            JsonNode root = jsonMapper.readTree(Files.readString(file));
            if (root == null || !root.isObject()) {
                return;
            }
            for (String agent : root.propertyNames()) {
                livePasses.add(agent);
            }
        } catch (Exception ignored) {
            // Empty proofs rather than failing dashboard startup.
        }
    }

    private synchronized void save() {
        if (file == null || jsonMapper == null) {
            return;
        }
        try {
            LinkedHashMap<String, Map<String, String>> body = new LinkedHashMap<>();
            livePasses.stream().sorted().forEach(agent -> body.put(agent, Map.of(
                    "source", "live_test",
                    "at", Instant.now().toString()
            )));
            Files.createDirectories(file.getParent());
            Files.writeString(file, jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException("Could not save agent proofs", e);
        }
    }
}
