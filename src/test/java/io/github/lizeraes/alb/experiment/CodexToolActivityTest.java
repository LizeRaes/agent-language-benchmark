package io.github.lizeraes.alb.experiment;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class CodexToolActivityTest {

    @Test
    void pairsMcpEventsAndKeepsShortRedactedPreviews() {
        var calls = new CodexToolActivity(JsonMapper.builder().build());
        assertTrue(calls.observe(1, """
                {"type":"item.started","item":{"id":"a","type":"mcp_tool_call","server":"java",
                 "tool":"search_rules","arguments":{"password":"secret-value","query":"temperature"}}}
                """));
        assertTrue(calls.observe(2, """
                {"type":"item.completed","item":{"id":"a","type":"mcp_tool_call","error":null,
                 "result":{"content":[{"type":"text","text":"Found 3 rules. Contact test@example.org.\\nSecond line."}]}}}
                """));
        var result = calls.bySequence();
        assertEquals(1, result.size());
        var call = result.get(2L);
        assertEquals("search_rules", call.command());
        assertEquals("java", call.source());
        assertTrue(call.arguments().startsWith("{\"password\":\"***\""));
        assertTrue(call.arguments().endsWith("…"));
        assertEquals("Found 3 rules. Contact ***.", call.response());
        assertNull(call.tokens());
    }

    @Test
    void recognizesSkillCommandsAndOnlyUsesExplicitItemUsage() {
        var calls = new CodexToolActivity(JsonMapper.builder().build());
        assertFalse(calls.observe(1, """
                {"type":"turn.completed","usage":{"input_tokens":900,"output_tokens":50}}
                """));
        assertFalse(calls.observe(2, """
                {"type":"item.completed","item":{"id":"echo","type":"command_execution",
                  "command":"echo cat .agents/skills/java/SKILL.md","exit_code":0}}
                """));
        assertTrue(calls.observe(3, """
                {"type":"item.completed","item":{"id":"read","type":"command_execution",
                  "command":"/bin/zsh -lc 'cat .agents/skills/java/SKILL.md'","exit_code":0,
                  "aggregated_output":"Read validation rules.","usage":{"input_tokens":4,"output_tokens":3,
                  "output_tokens_details":{"reasoning_tokens":2}}}}
                """));
        var call = calls.bySequence().get(3L);
        assertEquals("skill", call.kind());
        assertEquals("java", call.source());
        assertEquals("Read validation rules.", call.response());
        assertEquals(new CodexToolActivity.Tokens(4L, 3L, 2L), call.tokens());
    }
}
