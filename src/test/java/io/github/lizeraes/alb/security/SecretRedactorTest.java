package io.github.lizeraes.alb.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecretRedactorTest {

    @Test
    void redactsKeyShapedTokensAndBearerHeaders() {
        String text = "Authorization: Bearer sk-abcDEF1234567890\nGOOGLE key=AIzaSyDummyKeyValue123";
        String redacted = SecretRedactor.redact(text);
        assertFalse(redacted.contains("sk-abcDEF1234567890"));
        assertTrue(redacted.contains("***"));
        assertTrue(redacted.contains("Bearer"));
    }
    @Test
    void masksPersonalInformationAndMultilineKeysWhilePreservingJsonStructure() {
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        String json = """
                {"password":12345678,"email":"sample@example.com","model":"test-model",
                 "command":"--api-key some-dummy-secret","path":"/Users/fake-user/repository"}
                """;
        var cleaned = mapper.readTree(SecretRedactor.redact(json));
        org.junit.jupiter.api.Assertions.assertEquals("***", cleaned.path("password").asString());
        org.junit.jupiter.api.Assertions.assertEquals("test-model", cleaned.path("model").asString());
        assertFalse(cleaned.toString().contains("fake-user"));
        assertFalse(cleaned.toString().contains("some-dummy-secret"));
        var stream = new SecretRedactor.Stream();
        assertTrue(stream.redactLine("-----BEGIN PRIVATE KEY-----").contains("***"));
        assertFalse(stream.redactLine("private-key-body").contains("private-key-body"));
        assertTrue(stream.redactLine("-----END PRIVATE KEY-----").contains("***"));
        assertTrue(stream.redactLine("test-case passed").contains("test-case passed"));
    }
}
