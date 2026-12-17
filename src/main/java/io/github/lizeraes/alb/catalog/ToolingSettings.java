package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Component
public class ToolingSettings {
    public record Tool(String name, String version) {}
    public record Server(String name, String transport, String command, String arguments, String url,
                         String environment, List<Tool> tools, String jar, Integer port, String path, String displayName) {
        public Server {
            tools = tools == null ? List.of() : List.copyOf(tools);
        }
    }
    public record Language(List<String> jdkVersions, List<Server> mcpServers, List<Tool> tools) {
        public Language {
            jdkVersions = jdkVersions == null ? List.of() : List.copyOf(jdkVersions);
            mcpServers = mcpServers == null ? List.of() : List.copyOf(mcpServers);
            tools = tools == null ? List.of() : List.copyOf(tools);
        }
    }
    public record ServerOption(String name, String displayName, List<Tool> tools, boolean connectable, Integer port) {}
    public record Options(List<String> jdkVersions, List<ServerOption> mcpServers, List<Tool> tools) {}

    private final Path file;
    private final JsonMapper json;

    public ToolingSettings(AlbProperties properties, JsonMapper json) {
        this.file = properties.getPrivateDir().resolve("tooling-settings.json");
        this.json = json;
    }

    public Map<String, Language> read() {
        if (!Files.isRegularFile(file)) return Map.of();
        try {
            return json.readValue(Files.readString(file), new TypeReference<>() {});
        } catch (IOException | RuntimeException error) {
            throw new IllegalStateException("Could not read tooling settings", error);
        }
    }

    public Map<String, Options> options() {
        Map<String, Options> options = new LinkedHashMap<>();
        read().forEach((id, settings) -> options.put(id, new Options(settings.jdkVersions(),
                settings.mcpServers().stream().map(server -> new ServerOption(server.name(), server.displayName(), server.tools(),
                        Set.of("http", "jar").contains(server.transport()), server.port())).toList(),
                settings.tools())));
        return options;
    }

    public synchronized Language save(LanguageId language, Language proposed) {
        List<String> versions = language == LanguageId.JAVA
                ? proposed.jdkVersions().stream().map(String::strip).filter(value -> !value.isBlank()).distinct().toList()
                : List.of();
        List<Server> servers = proposed.mcpServers().stream().map(ToolingSettings::normalizeServer).toList();
        if (servers.stream().map(Server::name).distinct().count() != servers.size()) {
            throw new IllegalArgumentException("Use a different name for each MCP server in this language.");
        }
        Language next = new Language(versions, servers, proposed.tools().stream().map(ToolingSettings::normalizeTool).toList());
        Map<String, Language> settings = new LinkedHashMap<>(read());
        settings.put(language.id(), next);
        Path temp = null;
        try {
            Files.createDirectories(file.getParent());
            temp = Files.createTempFile(file.getParent(), ".tooling-settings-", ".json");
            json.writeValue(temp.toFile(), settings);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            throw new IllegalStateException("Could not save tooling settings", error);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // This file contains only a staged copy of the private settings.
                }
            }
        }
        return next;
    }

    private static Server normalizeServer(Server server) {
        String transport = required(server.transport(), "MCP transport");
        if (!Set.of("stdio", "http", "sse", "jar").contains(transport)) {
            throw new IllegalArgumentException("Choose a supported MCP transport.");
        }
        if ("jar".equals(transport)) {
            McpServers.validateJarName(server.jar());
            McpServers.localEndpoint(server.port(), server.path());
        } else if ("http".equals(transport) && !stripped(server.url()).isBlank()) {
            McpServers.validateEndpoint(server.url());
        }
        String displayName = stripped(server.displayName());
        return new Server(required(server.name(), "MCP server name"), transport, stripped(server.command()),
                stripped(server.arguments()), stripped(server.url()), stripped(server.environment()),
                server.tools().stream().map(ToolingSettings::normalizeTool).toList(),
                stripped(server.jar()), server.port(), stripped(server.path()), displayName.isBlank() ? null : displayName);
    }

    private static Tool normalizeTool(Tool tool) {
        return new Tool(required(tool.name(), "Tool name"), required(tool.version(), "Tool version"));
    }

    private static String required(String value, String label) {
        String result = stripped(value);
        if (result.isBlank()) throw new IllegalArgumentException(label + " is required.");
        return result;
    }

    private static String stripped(String value) {
        return Objects.toString(value, "").strip();
    }
}
