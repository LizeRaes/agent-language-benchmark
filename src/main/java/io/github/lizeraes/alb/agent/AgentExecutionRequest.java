package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.catalog.McpServers;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.ToolingProfile;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.function.Consumer;

public record AgentExecutionRequest(
        String runId,
        Path workspace,
        Path stdoutFile,
        Path stderrFile,
        Path eventsFile,
        String prompt,
        String model,
        LanguageId language,
        ToolingProfile toolingProfile,
        Duration timeout,
        Consumer<String> eventSink,
        Map<String, String> settings,
        McpServers.Binding mcp
) {
    public AgentExecutionRequest {
        settings = settings == null ? Map.of() : Map.copyOf(settings);
    }

    public String setting(String key, String fallback) {
        String value = settings.get(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value;
    }

    public boolean flag(String key, boolean fallback) {
        String value = settings.get(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return "true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value);
    }
}
