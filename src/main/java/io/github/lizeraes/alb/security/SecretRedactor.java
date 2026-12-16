package io.github.lizeraes.alb.security;

import io.github.lizeraes.alb.config.DotenvLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class SecretRedactor {

    private static final List<String> PROVIDER_KEYS = List.of(
            "OPENAI_API_KEY", "CODEX_API_KEY", "ANTHROPIC_API_KEY", "GEMINI_API_KEY",
            "GOOGLE_API_KEY", "CURSOR_API_KEY", "XAI_API_KEY"
    );

    private static final Pattern CREDENTIAL_NAME = Pattern.compile(
            "(?i)(?:api[_-]?key|access[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|"
                    + "password|passwd|passphrase|private[_-]?key|secret[_-]?key|auth[_-]?token|authorization|credential|(?:^|[_-])(?:token|secret|cookie)(?:$|[_-]))");
    private static final String FIELD = "(?:[\\w-]{1,48}[_-])?(?:api[_-]?key|access[_-]?key|access[_-]?token|"
            + "refresh[_-]?token|client[_-]?secret|password|passwd|passphrase|secret[_-]?key|auth[_-]?token|token|secret|private[_-]?key|credential)";
    private static final Pattern QUOTED_VALUE = Pattern.compile(
            "(?i)(\\b" + FIELD + "[\"']?\\s*[:=]\\s*)([\"'])(?:\\\\.|(?!\\2)[^\\r\\n])*?\\2");
    private static final Pattern BARE_VALUE = Pattern.compile(
            "(?i)(\\b" + FIELD + "[\"']?\\s*[:=]\\s*|--" + FIELD + "\\s+)(?![\"']|\\*\\*\\*)[^\\s,\"';}\\]]+");
    private static final Pattern KEY_SHAPED = Pattern.compile(
            "(?i)\\b(?:sk-[a-z0-9_-]{8,}|AIza[a-z0-9_-]{20,}|key-[a-z0-9_-]{12,}|"
                    + "gh[pousr]_[a-z0-9_]{12,}|github_pat_[a-z0-9_]{12,}|xox[baprs]-[a-z0-9-]{10,}|"
                    + "(?:AKIA|ASIA)[A-Z0-9]{16}|eyJ[a-z0-9_-]+\\.[a-z0-9_-]+\\.[a-z0-9_-]+)\\b");
    private static final Pattern AUTH = Pattern.compile("(?i)(\\b(?:Bearer|Basic)\\s+)[a-z0-9._+/=-]{6,}");
    private static final Pattern URL_USER_INFO = Pattern.compile("(?i)(\\b[a-z][a-z0-9+.-]*://)[^/@\\s]+@");
    private static final Pattern EMAIL = Pattern.compile("(?i)[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9.-]+\\.[a-z]{2,}");
    private static final Pattern HOME = Pattern.compile("(?i)(?:/Users/|/home/|[A-Z]:[\\\\/]+Users[\\\\/]+)[^/\\\\\\s\"'<>]+");
    private static final Pattern IDENTITY_FIELD = Pattern.compile(
            "(?i)(\\b(?:user[_-]?name|full[_-]?name|hostname|computer[_-]?name|account[_-]?id)[\"']?\\s*[:=]\\s*)([\"'])(?:\\\\.|(?!\\2)[^\\r\\n])*?\\2");
    private static final Pattern PRIVATE_KEY = Pattern.compile(
            "(?is)-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?(?:-----END [A-Z0-9 ]*PRIVATE KEY-----|\\z)");
    private static final String MASK = "***";
    private static final Set<String> IDENTITIES = operatorIdentities();

    private SecretRedactor() {}

    public static boolean credentialName(String text) {
        return text != null && CREDENTIAL_NAME.matcher(text.toLowerCase(Locale.ROOT)).find();
    }

    public static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = text;
        for (String secret : knownSecrets()) {
            if (secret.length() >= 4) {
                result = result.replace(secret, MASK);
            }
        }
        result = PRIVATE_KEY.matcher(result).replaceAll(MASK);
        result = QUOTED_VALUE.matcher(result).replaceAll("$1$2***$2");
        result = BARE_VALUE.matcher(result).replaceAll(match -> {
            String prefix = match.group(1);
            String replacement = prefix.matches(".*[\"']\\s*:\\s*$") ? "\"***\"" : MASK;
            return Matcher.quoteReplacement(prefix + replacement);
        });
        result = KEY_SHAPED.matcher(result).replaceAll(MASK);
        result = AUTH.matcher(result).replaceAll("$1***");
        result = URL_USER_INFO.matcher(result).replaceAll("$1");
        result = IDENTITY_FIELD.matcher(result).replaceAll("$1$2***$2");
        result = EMAIL.matcher(result).replaceAll(MASK);
        result = HOME.matcher(result).replaceAll("[home]");
        String temp = System.getProperty("java.io.tmpdir", "");
        if (temp.length() > 5) {
            result = result.replace(temp, "[tmp]/");
        }
        for (String identity : IDENTITIES) {
            result = redactIdentity(result, identity);
        }
        return result;
    }

    private static Set<String> operatorIdentities() {
        Set<String> values = new LinkedHashSet<>();
        values.add(System.getProperty("user.name", ""));
        values.add(System.getProperty("user.home", ""));
        for (String variable : List.of("FULLNAME", "HOSTNAME", "GIT_AUTHOR_NAME", "GIT_COMMITTER_NAME", "LOGNAME")) {
            values.add(System.getenv().getOrDefault(variable, ""));
        }
        values.add(localIdentity("git", "config", "--get", "user.name"));
        if (System.getProperty("os.name", "").startsWith("Mac")) {
            values.add(localIdentity("/usr/bin/id", "-F"));
        }
        return Set.copyOf(values);
    }

    private static String localIdentity(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (process.waitFor(1, TimeUnit.SECONDS) && process.exitValue() == 0) {
                return new String(process.getInputStream().readNBytes(1024), StandardCharsets.UTF_8).strip();
            }
            process.destroyForcibly();
        } catch (IOException ignored) {
            // Some installations have no local name configured.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return "";
    }

    private static String redactIdentity(String text, String identity) {
        if (identity == null || identity.length() < 3 || "root".equals(identity)) {
            return text;
        }
        return Pattern.compile("(?i)(?<![\\p{L}\\p{N}_])" + Pattern.quote(identity) + "(?![\\p{L}\\p{N}_])")
                .matcher(text).replaceAll(MASK);
    }

    public static List<String> redactArguments(List<String> arguments) {
        List<String> result = new ArrayList<>();
        boolean hideNext = false;
        for (String argument : arguments) {
            result.add(hideNext ? MASK : redact(argument));
            hideNext = !hideNext && argument.startsWith("-") && !argument.contains("=") && credentialName(argument);
        }
        return result;
    }

    public static Set<String> secretEnvKeys() {
        Set<String> keys = new LinkedHashSet<>(PROVIDER_KEYS);
        System.getenv().keySet().stream().filter(SecretRedactor::credentialName).forEach(keys::add);
        return keys;
    }

    private static Set<String> knownSecrets() {
        Set<String> values = new LinkedHashSet<>();
        for (Map.Entry<String, String> entry : DotenvLoader.values().entrySet()) {
            if (credentialName(entry.getKey()) && !entry.getValue().isBlank()) {
                values.add(entry.getValue());
            }
        }
        return values;
    }

    public static final class Stream {
        private boolean insidePrivateKey;

        public String redactLine(String line) {
            if (insidePrivateKey) {
                insidePrivateKey = !line.matches("(?i).*-----END [A-Z0-9 ]*PRIVATE KEY-----.*");
                return MASK;
            }
            if (line.matches("(?i).*-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*")) {
                insidePrivateKey = !line.matches("(?i).*-----END [A-Z0-9 ]*PRIVATE KEY-----.*");
            }
            return redact(line);
        }
    }
}
