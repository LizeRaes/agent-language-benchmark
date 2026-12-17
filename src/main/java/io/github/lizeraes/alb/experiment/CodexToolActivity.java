package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.security.SecretRedactor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Derives per-item activity from stored Codex CLI events, including historical runs. */
public final class CodexToolActivity {
    private static final Pattern SKILL_FOLDER = Pattern.compile("(?:\\.agents|\\.codex)/skills/([\\w.-]+)/");

    public record Tokens(Long input, Long output, Long reasoning) {}

    public record Call(String kind, String source, String command, String arguments, String response,
                       String status, Tokens tokens) {}

    private record Entry(long sequence, Call call, boolean completed) {}

    private final JsonMapper json;
    private final Map<String, Entry> calls = new HashMap<>();

    public CodexToolActivity(JsonMapper json) {
        this.json = json;
    }

    /** Returns true when the generic timeline should defer to this item's dedicated entry. */
    public boolean observe(long sequence, String payload) {
        if (!payload.startsWith("{")) return false;
        JsonNode event;
        try {
            event = json.readTree(payload);
        } catch (RuntimeException malformed) {
            return false;
        }
        if (event == null) return false;
        String type = event.path("type").asString("");
        boolean completed = "item.completed".equals(type);
        if (!completed && !"item.started".equals(type) && !"item.updated".equals(type)) return false;

        var item = event.path("item");
        String id = item.path("id").asString("");
        String key = id.isBlank() ? "#" + sequence : id;
        var previous = calls.get(key);
        var call = switch (item.path("type").asString("")) {
            case "mcp_tool_call" -> mcp(item, completed, previous == null ? null : previous.call());
            case "command_execution" -> skill(item, completed);
            default -> null;
        };
        if (call == null) return false;
        if (previous == null || (!previous.completed() && completed)) {
            calls.put(key, new Entry(sequence, call, completed));
        }
        return true;
    }

    public Map<Long, Call> bySequence() {
        var result = new HashMap<Long, Call>();
        calls.values().forEach(entry -> result.put(entry.sequence(), entry.call()));
        return result;
    }

    private Call mcp(JsonNode item, boolean completed, Call previous) {
        var result = item.path("result");
        var error = item.path("error");
        boolean failed = present(error) || "failed".equals(item.path("status").asString(""))
                || result.path("is_error").asBoolean(false) || result.path("isError").asBoolean(false);
        String response = present(error) ? error.path("message").asString(value(error)) : responseText(result);
        var usage = tokens(item.path("usage"));
        return new Call("mcp", fallback(preview(item.path("server").asString(""), 64), previous == null ? null : previous.source()),
                fallback(preview(item.path("tool").asString(""), 64), previous == null ? "tool" : previous.command()),
                fallback(preview(value(item.path("arguments")), 20), previous == null ? null : previous.arguments()),
                preview(response, 80), status(completed, failed), usage != null || previous == null ? usage : previous.tokens());
    }

    private static Call skill(JsonNode item, boolean completed) {
        String command = item.path("command").asString("");
        var folder = SKILL_FOLDER.matcher(command);
        while (folder.find()) {
            var action = SkillUsage.action(command, folder.group());
            if (!action.read() && !action.script()) continue;
            return new Call("skill", preview(folder.group(1), 64), preview(command, 110), null,
                    preview(item.path("aggregated_output").asString(""), 80),
                    status(completed, item.path("exit_code").asInt(0) != 0), tokens(item.path("usage")));
        }
        return null;
    }

    private static String responseText(JsonNode result) {
        for (var content : result.path("content")) {
            String text = content.path("text").asString("");
            if (!text.isBlank()) return text;
        }
        var structured = result.path("structured_content");
        if (!present(structured)) structured = result.path("structuredContent");
        return present(structured) ? value(structured) : value(result.isObject() ? result.path("text") : result);
    }

    private static Tokens tokens(JsonNode usage) {
        Long input = tokenCount(usage.path("input_tokens"));
        Long output = tokenCount(usage.path("output_tokens"));
        Long reasoning = tokenCount(usage.path("reasoning_output_tokens"));
        if (reasoning == null) reasoning = tokenCount(usage.path("output_tokens_details").path("reasoning_tokens"));
        return input == null && output == null && reasoning == null ? null : new Tokens(input, output, reasoning);
    }

    private static Long tokenCount(JsonNode value) {
        if (!value.isIntegralNumber() || !value.canConvertToLong()) return null;
        long count = value.asLong();
        return count >= 0 ? count : null;
    }

    private static String status(boolean completed, boolean failed) {
        if (failed) return "failed";
        return completed ? "completed" : "started";
    }

    private static boolean present(JsonNode node) {
        return !node.isMissingNode() && !node.isNull();
    }

    private static String value(JsonNode node) {
        if (!present(node)) return null;
        return node.isString() ? node.asString("") : node.toString();
    }

    private static String fallback(String value, String fallback) {
        return value == null ? fallback : value;
    }

    private static String preview(String text, int limit) {
        if (text == null || text.isBlank()) return null;
        String safe = SecretRedactor.redact(text);
        String line = safe.lines().map(String::strip).filter(value -> !value.isEmpty()).findFirst().orElse("");
        if (line.isEmpty()) return null;
        boolean truncated = line.codePointCount(0, line.length()) > limit;
        if (truncated) return line.substring(0, line.offsetByCodePoints(0, limit)) + "…";
        return line;
    }
}
