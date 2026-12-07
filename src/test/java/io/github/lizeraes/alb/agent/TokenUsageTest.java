package io.github.lizeraes.alb.agent;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TokenUsageTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void claudeAssistantSplitsUncachedCacheCreateAndCacheRead() {
        TokenUsage usage = TokenUsage.parse("""
                {"type":"assistant","message":{"usage":{"input_tokens":2,"cache_creation_input_tokens":6233,"cache_read_input_tokens":13525,"output_tokens":16}}}
                """, mapper);
        assertEquals("split", usage.convention);
        assertEquals(2L, usage.uncachedInput);
        assertEquals(6233L, usage.cacheCreation);
        assertEquals(13525L, usage.cacheRead);
        assertEquals(2 + 6233, usage.vizInput);
        assertEquals(13525L, usage.vizCache);
        assertEquals(16L, usage.vizOutput);
        assertEquals(2 + 6233 + 13525, usage.input);
        assertEquals(16, usage.output);
        assertEquals(13525, usage.cached);
        assertFalse(usage.cumulative);
        assertNull(usage.unclassified);
    }

    @Test
    void claudeResultIsSessionTotalNotUncachedTwo() {
        TokenUsage usage = TokenUsage.parse("""
                {"type":"result","usage":{"input_tokens":6,"cache_creation_input_tokens":8340,"cache_read_input_tokens":53872,"output_tokens":1157}}
                """, mapper);
        assertEquals(6 + 8340 + 53872, usage.input);
        assertEquals(6 + 8340, usage.vizInput);
        assertEquals(53872L, usage.vizCache);
        assertEquals(1157L, usage.vizOutput);
        assertEquals(1157, usage.output);
        assertEquals(53872, usage.cached);
        assertEquals(6 + 8340 + 53872 + 1157, usage.total);
        assertTrue(usage.cumulative);
    }

    @Test
    void claudeThinkingTokensStayInsideOutput() {
        TokenUsage usage = TokenUsage.parse("""
                {"type":"result","usage":{"input_tokens":8,"cache_creation_input_tokens":12046,"cache_read_input_tokens":77568,"output_tokens":3624,"output_tokens_details":{"thinking_tokens":280}}}
                """, mapper);
        assertEquals(280L, usage.reasoning);
        assertTrue(usage.reasoningIncludedInOutput);
        assertEquals(3624L, usage.vizOutput);
    }

    @Test
    void codexTurnCompletedInputAlreadyIncludesCache() {
        TokenUsage usage = TokenUsage.parse("""
                {"type":"turn.completed","usage":{"input_tokens":126567,"cached_input_tokens":106615,"cache_write_input_tokens":19824,"output_tokens":991,"reasoning_output_tokens":34}}
                """, mapper);
        assertEquals("inclusive", usage.convention);
        assertEquals(126567, usage.input);
        assertEquals(106615, usage.cached);
        assertEquals(106615L, usage.vizCache);
        assertEquals(126567 - 106615, usage.vizInput);
        assertEquals(128L, usage.uncachedInput);
        assertEquals(19824L, usage.cacheCreation);
        assertEquals(991, usage.output);
        assertEquals(34L, usage.reasoning);
        assertTrue(usage.reasoningIncludedInOutput);
        assertTrue(usage.cumulative);
        assertEquals(126567 + 991, usage.total);
    }

    @Test
    void cursorCamelCaseCacheReadsAreNotDropped() {
        TokenUsage usage = TokenUsage.parse("""
                {"type":"result","usage":{"inputTokens":18601,"outputTokens":2047,"cacheReadTokens":57856,"cacheWriteTokens":0,"reasoningTokens":333}}
                """, mapper);
        assertEquals("split", usage.convention);
        assertTrue(usage.cacheTelemetryPresent);
        assertEquals(18601L, usage.uncachedInput);
        assertEquals(0L, usage.cacheCreation);
        assertEquals(57856L, usage.cacheRead);
        assertEquals(18601L, usage.vizInput);
        assertEquals(57856L, usage.vizCache);
        assertEquals(2047L, usage.vizOutput);
        assertEquals(18601 + 57856, usage.input);
        assertEquals(333L, usage.reasoning);
        assertTrue(usage.reasoningIncludedInOutput);
        assertTrue(usage.cumulative);
    }

    @Test
    void geminiResultUsesTopLevelStatsNotPerModelChildren() {
        TokenUsage usage = TokenUsage.parse("""
                {"type":"result","stats":{"total_tokens":888526,"input_tokens":861896,"output_tokens":3122,"cached":764090,"input":97806,"models":{"gemini-3.8-flash":{"input_tokens":856375,"output_tokens":2966,"total_tokens":881764}}}}
                """, mapper);
        assertEquals("inclusive", usage.convention);
        assertEquals(861896, usage.input);
        assertEquals(764090, usage.cached);
        assertEquals(97806L, usage.uncachedInput);
        assertEquals(861896 - 764090, usage.vizInput);
        assertEquals(764090L, usage.vizCache);
        assertEquals(3122, usage.output);
        assertEquals(888526, usage.reportedTotal.longValue());
        assertEquals(888526L - 861896L - 3122L, usage.unclassified);
        assertEquals(861896 + 3122, usage.total);
        assertTrue(usage.cumulative);
    }

    @Test
    void geminiResidualIsUnclassifiedNotReasoning() {
        TokenUsage usage = TokenUsage.parse("""
                {"type":"result","stats":{"total_tokens":697167,"input_tokens":664233,"output_tokens":5800,"cached":587705,"input":76528}}
                """, mapper);
        assertEquals(697167L - 664233L - 5800L, usage.unclassified);
        assertNull(usage.reasoning);
    }

    @Test
    void missingCacheFieldIsNotZero() {
        TokenUsage usage = TokenUsage.parse("""
                {"type":"assistant","message":{"usage":{"input_tokens":412,"output_tokens":88}}}
                """, mapper);
        assertFalse(usage.cacheTelemetryPresent);
        assertNull(usage.cacheRead);
        assertNull(usage.vizCache);
        assertEquals(412, usage.input);
        assertEquals(88, usage.output);
    }

    @Test
    void geminiToolUseHasNoUsage() {
        TokenUsage usage = TokenUsage.parse("""
                {"type":"tool_use","tool_name":"run_shell_command","parameters":{"command":"which tsc"}}
                """, mapper);
        assertFalse(usage.present());
    }
}
