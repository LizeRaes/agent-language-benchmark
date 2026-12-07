package io.github.lizeraes.alb.agent;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelSnapshotTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void readsClaudeAssistantMessageModel() {
        var node = mapper.readTree("{\"type\":\"assistant\",\"message\":{\"model\":\"claude-sonnet-4-5-20250929\"}}");
        assertEquals("claude-sonnet-4-5-20250929", ModelSnapshot.fromJson(node).orElseThrow());
    }

    @Test
    void readsCodexSessionModel() {
        var node = mapper.readTree("{\"type\":\"thread.started\",\"model\":\"gpt-5.1-codex\"}");
        assertEquals("gpt-5.1-codex", ModelSnapshot.fromJson(node).orElseThrow());
    }

    @Test
    void readsNestedCursorResultModel() {
        var node = mapper.readTree("{\"type\":\"result\",\"message\":{\"model\":\"composer-1.5\"}}");
        assertEquals("composer-1.5", ModelSnapshot.fromJson(node).orElseThrow());
    }

    @Test
    void ignoresDefaultAndEmpty() {
        assertTrue(ModelSnapshot.fromJson(mapper.readTree("{\"model\":\"default\"}")).isEmpty());
        assertTrue(ModelSnapshot.fromLine("not json").isEmpty());
    }

    @Test
    void readsGeminiStatsModelsMapAndPrefersTheHeavierModel() {
        var node = mapper.readTree("""
                {"type":"result","stats":{"models":{"gemini-3.5-flash-lite":{"total_tokens":2026},"gemini-3.8-flash":{"total_tokens":270363}}}}
                """);
        assertEquals("gemini-3.8-flash", ModelSnapshot.fromJson(node).orElseThrow());
    }

    @Test
    void lastEventWinsWhenScanningALog() {
        List<Map<String, Object>> events = List.of(
                Map.of("payload_json", "{\"model\":\"claude-3-5-haiku-20241022\"}"),
                Map.of("payload_json", "{\"type\":\"result\",\"model\":\"claude-sonnet-4-5-20250929\"}")
        );
        assertEquals("claude-sonnet-4-5-20250929", ModelSnapshot.fromEvents(events).orElseThrow());
    }
}
