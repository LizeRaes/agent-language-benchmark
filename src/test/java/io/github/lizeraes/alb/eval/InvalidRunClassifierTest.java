package io.github.lizeraes.alb.eval;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvalidRunClassifierTest {

    @Test
    void detectsClaudeCreditError() {
        assertEquals("Credit balance is too low", InvalidRunClassifier.reason(
                "{\"type\":\"result\",\"result\":\"Credit balance is too low\"}"));
    }

    @Test
    void ignoresOrdinaryTestFailure() {
        assertNull(InvalidRunClassifier.reason("Tests run: 5, Failures: 2"));
    }

    @Test
    void detectsGeminiMissingAuthMethod() {
        String stderr = """
                YOLO mode is enabled. All tool calls will be automatically approved.
                Please set an Auth method in your /Users/lize/.gemini/settings.json or specify one of the following environment variables before running: GEMINI_API_KEY, GOOGLE_GENAI_USE_VERTEXAI, GOOGLE_GENAI_USE_GCA
                """;
        assertEquals("Authentication failed", InvalidRunClassifier.reason(stderr));
        assertEquals(
                "Please set an Auth method in your /Users/lize/.gemini/settings.json or specify one of the following environment variables before running: GEMINI_API_KEY, GOOGLE_GENAI_USE_VERTEXAI, GOOGLE_GENAI_USE_GCA",
                InvalidRunClassifier.providerMessage(stderr)
        );
    }

    @Test
    void prefersQuotaErrorOverJsonInit() {
        String stdout = """
                {"type":"init","timestamp":"2026-12-05T11:36:33.499Z","session_id":"43a03a48","model":"auto"}
                {"type":"result","status":"error","error":{"type":"Error","message":"[API Error: You have exhausted your daily quota on this model.]"}}
                """;
        String stderr = """
                YOLO mode is enabled. All tool calls will be automatically approved.
                Warning: Basic terminal detected (TERM=dumb).
                Error when talking to Gemini API TerminalQuotaError: You have exhausted your daily quota on this model.
                """;
        assertEquals("Provider quota exceeded", InvalidRunClassifier.reason(stdout, stderr));
        String detail = InvalidRunClassifier.providerMessage(stdout, stderr);
        assertTrue(detail != null && detail.toLowerCase().contains("quota"));
    }
}
