package io.github.lizeraes.alb.experiment;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveProgressServiceTest {

    private final LiveProgressService service = new LiveProgressService(null, JsonMapper.builder().build());

    @Test
    void tokenHealthTurnsOrangeAfterTenSecondsWithoutTokens() {
        Instant started = Instant.parse("2026-01-01T00:00:00Z");
        assertEquals("ok", LiveProgressService.health(true, started.plusSeconds(1), started,
                LiveProgressService.TOKEN_STALE, started.plusSeconds(10)));
        assertEquals("stale", LiveProgressService.health(true, started, started,
                LiveProgressService.TOKEN_STALE, started.plusSeconds(11)));
        assertEquals("idle", LiveProgressService.health(false, started, started,
                LiveProgressService.TOKEN_STALE, started.plusSeconds(30)));
    }

    @Test
    void codeHealthTurnsOrangeAfterTwentySecondsWithoutEdits() {
        Instant started = Instant.parse("2026-01-01T00:00:00Z");
        assertEquals("ok", LiveProgressService.health(true, started.plusSeconds(5), started,
                LiveProgressService.CODE_STALE, started.plusSeconds(20)));
        assertEquals("stale", LiveProgressService.health(true, started, started,
                LiveProgressService.CODE_STALE, started.plusSeconds(21)));
    }

    @Test
    void extractsClaudeUsageAndAssistantText() {
        String line = """
                {"type":"assistant","message":{"content":[{"type":"text","text":"I'll fix the Kelvin conversion."}],"usage":{"input_tokens":412,"output_tokens":88}}}
                """;
        LiveProgressService.TokenDelta tokens = service.extractTokens(line);
        assertEquals(412, tokens.input);
        assertEquals(88, tokens.output);
        assertTrue(tokens.sawUsage());
        assertFalse(tokens.cumulative);
        assertEquals("I'll fix the Kelvin conversion.", service.extractReadable(line));
        LiveProgressService.TokenDelta claude = service.extractTokens("""
                {"type":"assistant","message":{"usage":{"input_tokens":2,"cache_creation_input_tokens":6233,"cache_read_input_tokens":13525,"output_tokens":16}}}
                """);
        assertEquals(19760, claude.input);
        assertEquals(16, claude.output);
        assertEquals(13525, claude.cached);
    }

    @Test
    void extractsGeminiStatsTokensAndSkipsPromptNoise() {
        String result = """
                {"type":"result","status":"error","error":{"message":"[API Error: You have exhausted your daily quota on this model.]"},"stats":{"total_tokens":362515,"input_tokens":346133,"output_tokens":2053}}
                """;
        LiveProgressService.TokenDelta tokens = service.extractTokens(result);
        assertEquals(346133, tokens.input);
        assertEquals(2053, tokens.output);
        assertEquals(346133 + 2053, tokens.total);
        assertTrue(tokens.sawUsage());
        assertTrue(tokens.cumulative);
        assertEquals("[API Error: You have exhausted your daily quota on this model.]", service.extractReadable(result));
        assertEquals(null, service.extractReadable("{\"type\":\"init\",\"model\":\"auto\"}"));
        assertEquals(null, service.extractReadable("{\"type\":\"message\",\"role\":\"user\",\"content\":\"You are solving a coding-agent benchmark task.\"}"));
        assertEquals("read_file · converter/temperature.py", service.extractReadable(
                "{\"type\":\"tool_use\",\"tool_name\":\"read_file\",\"parameters\":{\"file_path\":\"converter/temperature.py\"}}"));
    }

    @Test
    void extractReadableSummarizesCursorStreamJson() {
        assertEquals("CLI connected · Auto", service.extractReadable("""
                {"type":"system","subtype":"init","model":"Auto","apiKeySource":"env"}
                """));
        assertEquals("Thinking · Investigating race conditions", service.extractReadable("""
                {"type":"thinking","subtype":"delta","text":"Investigating race conditions"}
                """));
        assertEquals("Glob · **/*", service.extractReadable("""
                {"type":"tool_call","subtype":"started","tool_call":{"globToolCall":{"args":{"globPattern":"**/*"}}}}
                """));
        assertEquals("Read · spec.md", service.extractReadable("""
                {"type":"tool_call","subtype":"started","tool_call":{"readToolCall":{"args":{"path":"/tmp/agent/spec.md"}}}}
                """));
        assertEquals("Edit · aggregator.ts", service.extractReadable("""
                {"type":"tool_call","subtype":"started","tool_call":{"editToolCall":{"args":{"path":"src/aggregator.ts"}}}}
                """));
        assertEquals(null, service.extractReadable("""
                {"type":"tool_call","subtype":"completed","tool_call":{"readToolCall":{"args":{"path":"spec.md"}}}}
                """));
    }

    @Test
    void cursorHeartbeatsAreStreamTrafficNotTokenTraffic() {
        service.markPromptSent("cursor-live");
        service.onEvent("cursor-live", """
                {"type":"thinking","subtype":"delta","text":"**Investigating Race Conditions**"}
                """);
        Map<String, Object> snap = service.snapshot("cursor-live", Map.of(
                "status", "agent_running",
                "agent", "cursor"
        ));
        assertEquals("idle", snap.get("tokenHealth"));
        assertEquals("ok", snap.get("streamHealth"));
        assertEquals(false, snap.get("tokensReported"));
        assertEquals("this CLI reports usage when the run finishes", snap.get("tokenNote"));
        assertTrue(String.valueOf(snap.get("rawStream")).contains("thinking"));
        assertTrue(String.valueOf(snap.get("preview")).contains("Thinking ·"));
        assertTrue(String.valueOf(snap.get("activityNote")).contains("Investigating"));
    }

    @Test
    void extractReadableSummarizesAssistantToolUse() {
        String write = """
                {"type":"assistant","message":{"content":[{"type":"tool_use","name":"Write","input":{"path":"src/main/java/io/alb/convert/TemperatureConverter.java"}}]}}
                """;
        assertEquals("Write · TemperatureConverter.java", service.extractReadable(write));
        String bash = """
                {"type":"assistant","message":{"content":[{"type":"tool_use","name":"Bash","input":{"command":"mvn -q test","description":"Run tests"}}]}}
                """;
        assertEquals("Bash · Run tests", service.extractReadable(bash));
    }

    @Test
    void extractFinalMessagePrefersResultTextOverTruncatedPreview() {
        String assistant = """
                {"type":"assistant","message":{"content":[{"type":"text","text":"Working on the converter."}]}}
                """;
        String result = """
                {"type":"result","subtype":"success","is_error":false,"result":"I fixed Celsius to Fahrenheit using 9/5 + 32 and Kelvin using 273.15."}
                """;
        assertEquals(
                "I fixed Celsius to Fahrenheit using 9/5 + 32 and Kelvin using 273.15.",
                service.extractFinalMessage(java.util.List.of(assistant, result))
        );
    }

    @Test
    void clockDoesNotStartWhileQueuedOrPreparing() {
        LiveProgress queued = service.start("run-q", "queued");
        assertEquals(null, queued.startedAt);
        Map<String, Object> waiting = service.snapshot("run-q", Map.of(
                "status", "queued",
                "created_at", "2026-01-01T00:00:00Z"
        ));
        assertEquals(0L, waiting.get("elapsedSeconds"));
        assertEquals(null, waiting.get("startedAt"));
        assertEquals(false, waiting.get("clockRunning"));

        service.setStatus("run-q", "preparing", "setup");
        assertEquals(null, queued.startedAt);
        Map<String, Object> preparing = service.snapshot("run-q", Map.of("status", "preparing"));
        assertEquals(0L, preparing.get("elapsedSeconds"));
        assertEquals(false, preparing.get("clockRunning"));
    }

    @Test
    void clockDoesNotStartUntilThePromptIsSent() {
        LiveProgress progress = service.start("run-p", "queued");
        service.setStatus("run-p", "agent_running", "Agent is working");
        assertEquals(null, progress.startedAt);
        service.markPromptSent("run-p");
        assertTrue(progress.startedAt != null);
    }

    @Test
    void clockStartsWithTheAgentAndFreezesAfterTheCliStops() throws InterruptedException {
        LiveProgress progress = service.start("run-a", "queued");
        service.markPromptSent("run-a");
        assertTrue(progress.startedAt != null);
        assertEquals(null, progress.endedAt);
        Thread.sleep(20);
        Map<String, Object> running = service.snapshot("run-a", Map.of(
                "status", "agent_running",
                "model", "claude-sonnet-4-5-20250929"
        ));
        assertEquals(true, running.get("clockRunning"));
        assertTrue((Long) running.get("elapsedSeconds") >= 0);

        service.markAgentFinished("run-a");
        Instant ended = progress.endedAt;
        assertTrue(ended != null);
        assertEquals(false, service.snapshot("run-a", Map.of("status", "agent_running")).get("clockRunning"));
        service.setStatus("run-a", "evaluating", "Running hidden tests");
        assertEquals(ended, progress.endedAt);
        long frozen = (Long) service.snapshot("run-a", Map.of("status", "evaluating")).get("elapsedSeconds");
        Thread.sleep(20);
        assertEquals(frozen, service.snapshot("run-a", Map.of("status", "evaluating")).get("elapsedSeconds"));
        assertEquals(false, service.snapshot("run-a", Map.of("status", "evaluating")).get("clockRunning"));
    }

    @Test
    void humanStatusExplainsPreparing() {
        assertEquals("Setting up a fresh workspace", LiveProgressService.humanStatus("preparing"));
        assertEquals("Agent is working", LiveProgressService.humanStatus("agent_running"));
        assertEquals("this CLI reports usage when the run finishes",
                LiveProgressService.tokenNote(true, false, false));
        assertEquals("CLI stopped before it reported usage",
                LiveProgressService.tokenNote(false, false, false, true));
        assertFalse(LiveProgressService.streamsUsage("gemini"));
        assertTrue(LiveProgressService.streamsUsage("claude-code"));
        assertEquals("Running hidden tests", LiveProgressService.humanStatus("evaluating"));
    }
}
