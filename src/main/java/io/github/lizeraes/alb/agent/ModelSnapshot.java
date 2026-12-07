package io.github.lizeraes.alb.agent;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ModelSnapshot {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String[] KEYS = {
            "model", "model_id", "modelId", "model_name", "modelName", "resolved_model"
    };

    private ModelSnapshot() {
    }

    public static Optional<String> fromJson(JsonNode node) {
        if (node == null || node.isNull()) {
            return Optional.empty();
        }
        String found = scan(node, 0);
        return Optional.ofNullable(clean(found));
    }

    public static Optional<String> fromLine(String line) {
        if (line == null) {
            return Optional.empty();
        }
        String trimmed = line.trim();
        if (!trimmed.startsWith("{")) {
            return Optional.empty();
        }
        try {
            return fromJson(MAPPER.readTree(trimmed));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public static Optional<String> fromEvents(List<Map<String, Object>> events) {
        String last = null;
        if (events == null) {
            return Optional.empty();
        }
        for (Map<String, Object> event : events) {
            Object payload = event.get("payload_json");
            if (payload == null) {
                payload = event.get("readable");
            }
            Optional<String> found = fromLine(payload == null ? null : String.valueOf(payload));
            if (found.isPresent()) {
                last = found.get();
            }
        }
        return Optional.ofNullable(last);
    }

    public static void capture(JsonNode node, AbstractCliAdapter.EventAccumulator accumulator) {
        fromJson(node).ifPresent(value -> {
            if (accumulator.modelSnapshot == null || value.length() > accumulator.modelSnapshot.length()) {
                accumulator.modelSnapshot = value;
            }
        });
    }

    private static String scan(JsonNode node, int depth) {
        if (node == null || depth > 6) {
            return null;
        }
        if (node.isObject()) {
            for (String key : KEYS) {
                JsonNode value = node.get(key);
                if (value != null && value.isString() && looksLikeModel(value.asString(""))) {
                    return value.asString("");
                }
            }
            String fromModelsMap = dominantModelKey(node.get("models"));
            if (fromModelsMap != null) {
                return fromModelsMap;
            }
            for (String name : node.propertyNames()) {
                String found = scan(node.get(name), depth + 1);
                if (found != null) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                String found = scan(child, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String dominantModelKey(JsonNode models) {
        if (models == null || !models.isObject()) {
            return null;
        }
        String best = null;
        long bestTokens = -1;
        for (String name : models.propertyNames()) {
            if (!looksLikeModel(name)) {
                continue;
            }
            JsonNode child = models.get(name);
            long tokens = 0;
            if (child != null && child.isObject()) {
                JsonNode total = child.get("total_tokens");
                if (total != null && total.isNumber()) {
                    tokens = total.asLong();
                }
            }
            if (best == null || tokens >= bestTokens) {
                best = name;
                bestTokens = tokens;
            }
        }
        return best;
    }

    private static boolean looksLikeModel(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.length() < 3 || trimmed.length() > 120) {
            return false;
        }
        String lower = trimmed.toLowerCase();
        if (lower.equals("default") || lower.equals("auto") || lower.equals("unknown")) {
            return false;
        }
        return lower.contains("claude")
                || lower.contains("gpt")
                || lower.contains("o1")
                || lower.contains("o3")
                || lower.contains("o4")
                || lower.contains("codex")
                || lower.contains("gemini")
                || lower.contains("grok")
                || lower.contains("sonnet")
                || lower.contains("opus")
                || lower.contains("haiku")
                || lower.contains("cursor")
                || lower.contains("composer")
                || trimmed.contains("-")
                || trimmed.contains("/");
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isBlank() ? null : trimmed;
    }
}
