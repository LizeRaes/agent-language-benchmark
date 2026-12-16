package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.config.AlbProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AgentSettingsStore {

    private final Path file;
    private final Path legacyFile;
    private final Path rollbackFile;
    private final JsonMapper jsonMapper;
    private final ConcurrentHashMap<String, Map<String, String>> settings = new ConcurrentHashMap<>();

    public AgentSettingsStore(AlbProperties properties, JsonMapper jsonMapper) {
        this.file = properties.getPrivateDir().resolve("agent-settings.json");
        this.legacyFile = properties.getDataDir().resolve("agent-settings.json");
        this.rollbackFile = properties.getPrivateDir().resolve("legacy-data/agent-settings.json");
        this.jsonMapper = jsonMapper;
        load();
    }

    public Map<String, String> get(String agentId) {
        return new LinkedHashMap<>(settings.getOrDefault(agentId, Map.of()));
    }

    public Map<String, String> put(String agentId, Map<String, String> next) {
        LinkedHashMap<String, String> clean = new LinkedHashMap<>();
        if (next != null) {
            next.forEach((key, value) -> {
                if (key != null && !key.isBlank() && value != null) {
                    clean.put(key, value);
                }
            });
        }
        settings.put(agentId, clean);
        save();
        return get(agentId);
    }

    private synchronized void load() {
        settings.clear();
        Path source = Files.isRegularFile(file) ? file : legacyFile;
        if (!Files.isRegularFile(source)) {
            source = rollbackFile;
        }
        if (!Files.isRegularFile(source)) {
            return;
        }
        try {
            JsonNode root = jsonMapper.readTree(Files.readString(source));
            if (root == null || !root.isObject()) {
                return;
            }
            for (String agent : root.propertyNames()) {
                JsonNode node = root.get(agent);
                if (node == null || !node.isObject()) {
                    continue;
                }
                LinkedHashMap<String, String> values = new LinkedHashMap<>();
                for (String key : node.propertyNames()) {
                    JsonNode value = node.get(key);
                    if (value != null && value.isString()) {
                        values.put(key, value.asString(""));
                    } else if (value != null && (value.isBoolean() || value.isNumber())) {
                        values.put(key, value.asString(""));
                    }
                }
                settings.put(agent, values);
            }
        } catch (Exception ignored) {
            // Keep empty in-memory settings rather than failing dashboard startup.
        }
    }

    private synchronized void save() {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(new LinkedHashMap<>(settings)));
        } catch (Exception e) {
            throw new IllegalStateException("Could not save agent settings", e);
        }
    }
}
