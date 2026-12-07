package io.github.lizeraes.alb.eval;

import java.util.Locale;

public final class InvalidRunClassifier {

    private InvalidRunClassifier() {
    }

    public static String reason(String... texts) {
        String haystack = join(texts).toLowerCase(Locale.ROOT);
        if (haystack.isBlank()) {
            return null;
        }
        if (haystack.contains("credit balance is too low") || haystack.contains("credit balance too low")) {
            return "Credit balance is too low";
        }
        if (contains(haystack, "insufficient credit", "out of credits", "no credits")) {
            return "Credit balance is too low";
        }
        if (contains(haystack, "usage limit", "quota exceeded", "exhausted your daily quota", "current quota")) {
            return "Provider quota exceeded";
        }
        if (haystack.contains("billing")) {
            return "Provider billing error";
        }
        if (contains(haystack, "invalid api key", "incorrect api key", "authentication",
                "not logged in", "unauthorized", "auth required", "auth method",
                "gemini_api_key", "please set an auth", "environment variables before running",
                "missing api key", "no api key", "not authenticated")) {
            return "Authentication failed";
        }
        return null;
    }

    public static String providerMessage(String... texts) {
        String best = null;
        int bestScore = -1;
        for (String text : texts) {
            if (text == null || text.isBlank()) {
                continue;
            }
            for (String raw : text.split("\\R")) {
                String line = raw.trim();
                if (line.isEmpty() || skipLine(line)) {
                    continue;
                }
                String extracted = extractJsonError(line);
                String candidate = extracted != null ? extracted : line;
                int score = score(candidate);
                if (score > bestScore) {
                    bestScore = score;
                    best = candidate;
                }
            }
        }
        if (best == null) {
            return null;
        }
        return best.length() > 400 ? best.substring(0, 397) + "…" : best;
    }

    private static boolean skipLine(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        return lower.startsWith("yolo mode")
                || lower.startsWith("loaded cached")
                || lower.startsWith("debug:")
                || lower.startsWith("warning:")
                || lower.startsWith("[startup]")
                || lower.startsWith("ripgrep is not available")
                || lower.startsWith("at ")
                || lower.startsWith("cause:");
    }

    private static String extractJsonError(String line) {
        if (!line.startsWith("{") || !line.contains("\"error\"")) {
            return null;
        }
        int message = line.toLowerCase(Locale.ROOT).indexOf("\"message\"");
        if (message < 0) {
            return null;
        }
        int colon = line.indexOf(':', message);
        int startQuote = line.indexOf('"', colon + 1);
        if (startQuote < 0) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        for (int i = startQuote + 1; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && i + 1 < line.length()) {
                char next = line.charAt(i + 1);
                if (next == 'n') {
                    out.append(' ');
                    i++;
                    continue;
                }
                out.append(next);
                i++;
                continue;
            }
            if (c == '"') {
                break;
            }
            out.append(c);
        }
        String value = out.toString().strip();
        return value.isBlank() ? null : value;
    }

    private static int score(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        if (contains(lower, "quota", "exhausted", "credit balance", "auth method", "unauthorized",
                "api key", "429", "rate-limit", "rate limit")) {
            return 3;
        }
        if (line.startsWith("{")) {
            return 0;
        }
        return 1;
    }

    private static boolean contains(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static String join(String... texts) {
        StringBuilder out = new StringBuilder();
        for (String text : texts) {
            if (text != null && !text.isBlank()) {
                if (!out.isEmpty()) {
                    out.append('\n');
                }
                out.append(text);
            }
        }
        return out.toString();
    }
}
