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
}
