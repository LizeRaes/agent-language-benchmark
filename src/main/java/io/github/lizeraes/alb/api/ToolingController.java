package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.catalog.ToolingSettings;
import io.github.lizeraes.alb.catalog.McpServers;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import io.github.lizeraes.alb.domain.LanguageId;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/tooling")
public class ToolingController {
    private final ToolingSettings settings;

    private final McpServers mcp;

    public ToolingController(ToolingSettings settings, McpServers mcp) {
        this.settings = settings;
        this.mcp = mcp;
    }

    public record Connection(String name) {}

    @GetMapping("/mcp/jars")
    public McpServers.Catalog jars() {
        return mcp.catalog();
    }

    @PostMapping(value = "/mcp/{language}/start", consumes = "application/json")
    public McpServers.Status start(@PathVariable String language, @RequestBody Connection request, HttpServletRequest http) {
        requireLocal(http);
        return mcp.startAndTest(LanguageId.fromId(language), request.name());
    }

    @PostMapping(value = "/mcp/ports/{port}/stop", consumes = "application/json")
    public Map<String, Boolean> stop(@PathVariable int port, HttpServletRequest http) {
        requireLocal(http);
        mcp.stop(port);
        return Map.of("stopped", true);
    }

    @PostMapping(value = "/mcp/compat/{port}", consumes = "application/json")
    public ResponseEntity<JsonNode> compatibility(@PathVariable int port, @RequestBody JsonNode request,
                                                   HttpServletRequest http) {
        requireLocal(http);
        return mcp.legacyTools(port, request);
    }

    private static void requireLocal(HttpServletRequest request) {
        if (!java.util.Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1").contains(request.getRemoteAddr())) {
            throw new IllegalArgumentException("Manage MCP server processes from the local dashboard.");
        }
    }

    @GetMapping("/settings")
    public Map<String, ToolingSettings.Language> read() {
        return settings.read();
    }

    @PutMapping("/settings/{language}")
    public ToolingSettings.Language save(@PathVariable String language, @RequestBody ToolingSettings.Language request) {
        return settings.save(LanguageId.fromId(language), request);
    }

    @GetMapping("/options")
    public Map<String, ToolingSettings.Options> options() {
        return settings.options();
    }
}
