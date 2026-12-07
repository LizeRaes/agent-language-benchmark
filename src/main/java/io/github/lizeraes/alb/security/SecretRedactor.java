package io.github.lizeraes.alb.security;

import io.github.lizeraes.alb.config.DotenvLoader;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class SecretRedactor {

    private static final List<String> SECRET_KEYS = List.of(
            "OPENAI_API_KEY",
            "CODEX_API_KEY",
            "ANTHROPIC_API_KEY",
            "GEMINI_API_KEY",
            "GOOGLE_API_KEY",
            "CURSOR_API_KEY",
            "XAI_API_KEY"
    );

    private static final Pattern KEY_SHAPED = Pattern.compile(
            "(?i)(sk-[a-z0-9_\\-]{8,}|sk-ant-[a-z0-9_\\-]{8,}|aiza[a-z0-9_\\-]{8,}|key-[a-z0-9_\\-]{12,})"
    );

    private static final Pattern BEARER = Pattern.compile("(?i)(bearer\\s+)[a-z0-9._\\-]+");

    private SecretRedactor() {
    }

    public static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String redacted = text;
        for (String secret : knownSecrets()) {
            if (secret.length() >= 8) {
                redacted = redacted.replace(secret, "***");
            }
        }
        redacted = KEY_SHAPED.matcher(redacted).replaceAll("***");
        redacted = BEARER.matcher(redacted).replaceAll("$1***");
        return redacted;
    }

    public static Set<String> secretEnvKeys() {
        return new LinkedHashSet<>(SECRET_KEYS);
    }

    private static Set<String> knownSecrets() {
        Set<String> values = new LinkedHashSet<>();
        for (String key : SECRET_KEYS) {
            String value = DotenvLoader.get(key);
            if (value != null && !value.isBlank()) {
                values.add(value);
            }
            String env = System.getenv(key);
            if (env != null && !env.isBlank()) {
                values.add(env);
            }
        }
        return values;
    }
}
