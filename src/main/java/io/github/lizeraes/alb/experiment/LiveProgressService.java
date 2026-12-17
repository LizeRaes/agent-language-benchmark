package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.agent.ModelSnapshot;
import io.github.lizeraes.alb.agent.TokenUsage;
import io.github.lizeraes.alb.analysis.SpendEstimator;
import io.github.lizeraes.alb.domain.RunStatus;
import io.github.lizeraes.alb.eval.DiffService;
import io.github.lizeraes.alb.persistence.RunRepository;
import io.github.lizeraes.alb.security.SecretRedactor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class LiveProgressService {

    public static final Duration TOKEN_STALE = Duration.ofSeconds(10);
    public static final Duration CODE_STALE = Duration.ofSeconds(20);

    private final ConcurrentHashMap<String, LiveProgress> live = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Instant> lastPersist = new ConcurrentHashMap<>();
    private final RunRepository repository;
    private final JsonMapper jsonMapper;

    public LiveProgressService(RunRepository repository, JsonMapper jsonMapper) {
        this.repository = repository;
        this.jsonMapper = jsonMapper;
    }

    public LiveProgress start(String runId, String status) {
        LiveProgress created = new LiveProgress();
        LiveProgress existing = live.putIfAbsent(runId, created);
        LiveProgress progress = existing == null ? created : existing;
        if (existing == null) {
            synchronized (progress) {
                progress.runId = runId;
                progress.lastEventAt = Instant.now();
                progress.activityNote = humanStatus(status);
                hydrate(progress, runId);
                applyStatus(progress, status);
            }
            persist(progress, true);
        }
        return progress;
    }

    public void setStatus(String runId, String status, String note) {
        LiveProgress progress = start(runId, status);
        synchronized (progress) {
            applyStatus(progress, status);
            progress.activityNote = note != null ? note : humanStatus(status);
            progress.lastEventAt = Instant.now();
        }
        persist(progress, true);
    }

    public void flushAll() {
        for (LiveProgress progress : live.values()) {
            persist(progress, true);
        }
    }

    public void finish(String runId, String status, String note) {
        LiveProgress progress = start(runId, status);
        synchronized (progress) {
            applyStatus(progress, status);
            progress.activityNote = note != null ? note : humanStatus(status);
            progress.lastEventAt = Instant.now();
        }
        persist(progress, true);
    }

    public void onEvent(String runId, String rawLine) {
        LiveProgress progress = start(runId, RunStatus.AGENT_RUNNING.id());
        Instant now = Instant.now();
        String line = SecretRedactor.redact(rawLine == null ? "" : rawLine);
        TokenDelta tokens = extractTokens(line);
        String readable = extractReadable(line);
        Optional<String> model = ModelSnapshot.fromLine(line);
        synchronized (progress) {
            if (progress.startedAt == null && !afterAgent(progress.status)) {
                progress.status = RunStatus.AGENT_RUNNING.id();
                progress.startedAt = Instant.now();
            }
            model.ifPresent(value -> {
                if (progress.modelSnapshot == null || value.length() > progress.modelSnapshot.length()) {
                    progress.modelSnapshot = value;
                }
            });
            progress.lastEventAt = now;
            progress.appendRaw(line);
            if (tokens.sawUsage()) {
                if (tokens.cumulative) {
                    progress.inputTokens = tokens.input;
                    progress.outputTokens = tokens.output;
                    progress.totalTokens = tokens.total;
                    progress.cachedTokens = tokens.cached;
                    progress.lastUsageFingerprint = tokens.fingerprint;
                } else if (!tokens.fingerprint.equals(progress.lastUsageFingerprint)) {
                    progress.inputTokens = Math.max(progress.inputTokens, tokens.input);
                    progress.outputTokens += tokens.output;
                    progress.cachedTokens = Math.max(progress.cachedTokens, tokens.cached);
                    progress.totalTokens = Math.max(progress.totalTokens, progress.inputTokens + progress.outputTokens);
                    progress.lastUsageFingerprint = tokens.fingerprint;
                }
                progress.lastTokenAt = now;
            }
            if (readable != null) {
                progress.appendPreview(readable);
                progress.activityNote = summarize(readable);
            }
        }
        persist(progress, false);
    }

    public void onCode(String runId, DiffService.DiffStats diff) {
        LiveProgress progress = live.get(runId);
        if (progress == null || diff == null) {
            return;
        }
        boolean changed;
        synchronized (progress) {
            changed = diff.linesAdded() != progress.linesAdded
                    || diff.linesRemoved() != progress.linesRemoved
                    || diff.filesChanged() != progress.filesChanged;
            progress.linesAdded = diff.linesAdded();
            progress.linesRemoved = diff.linesRemoved();
            progress.filesChanged = diff.filesChanged();
            if (changed && (diff.filesChanged() > 0 || diff.linesAdded() + diff.linesRemoved() > 0)) {
                progress.lastCodeAt = Instant.now();
                progress.activityNote = "Writing code · +" + diff.linesAdded() + " / −" + diff.linesRemoved()
                        + " across " + diff.filesChanged() + " files";
            }
        }
        persist(progress, changed);
    }

    public void sampleWorkspace(String runId, Path workspace, DiffService diffs) {
        if (workspace == null) {
            return;
        }
        onCode(runId, diffs.capture(workspace, false));
    }

    public Map<String, Object> snapshot(String runId, Map<String, Object> runRow) {
        LiveProgress progress = live.get(runId);
        String status = progress != null ? progress.status : str(runRow.get("status"));
        Instant started = progress != null && progress.startedAt != null
                ? progress.startedAt
                : firstTime(runRow.get("agent_started_at"), waiting(status) ? null : runRow.get("started_at"));
        Instant ended = progress != null && progress.endedAt != null
                ? progress.endedAt
                : parseTime(runRow.get("agent_ended_at"));
        Instant lastToken = progress != null ? progress.lastTokenAt : parseTime(runRow.get("last_token_at"));
        Instant lastCode = progress != null ? progress.lastCodeAt : parseTime(runRow.get("last_code_at"));
        Instant lastEvent = progress != null ? progress.lastEventAt : parseTime(runRow.get("last_event_at"));
        long input = progress != null && progress.inputTokens > 0 ? progress.inputTokens : asLong(runRow.get("live_input_tokens"));
        long output = progress != null && progress.outputTokens > 0 ? progress.outputTokens : asLong(runRow.get("live_output_tokens"));
        long total = progress != null && progress.totalTokens > 0 ? progress.totalTokens : asLong(runRow.get("live_total_tokens"));
        long cached = progress != null && progress.cachedTokens > 0 ? progress.cachedTokens : asLong(runRow.get("live_cached_tokens"));
        int added = progress != null ? progress.linesAdded : asInt(runRow.get("live_lines_added"));
        int removed = progress != null ? progress.linesRemoved : asInt(runRow.get("live_lines_removed"));
        int files = progress != null ? progress.filesChanged : asInt(runRow.get("live_files_changed"));
        String preview = progress != null ? progress.previewText() : str(runRow.get("live_preview"));
        String note = progress != null ? progress.activityNote : str(runRow.get("last_activity_note"));
        Instant now = Instant.now();
        boolean paused = (progress != null && progress.paused) || "paused".equals(status);
        boolean active = !RunStatus.fromId(status == null ? "queued" : status).terminal();
        boolean clockRunning = "agent_running".equals(status) && started != null && ended == null && !paused;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runId", runId);
        body.put("status", status);
        body.put("statusLabel", humanStatus(status));
        body.put("activityNote", note == null || note.isBlank() ? humanStatus(status) : note);
        body.put("inputTokens", input);
        body.put("outputTokens", output);
        body.put("totalTokens", total);
        body.put("cachedTokens", cached);
        body.put("linesAdded", added);
        body.put("linesRemoved", removed);
        body.put("filesChanged", files);
        body.put("preview", preview == null ? "" : preview);
        body.put("lastTokenAt", lastToken == null ? null : lastToken.toString());
        body.put("lastCodeAt", lastCode == null ? null : lastCode.toString());
        body.put("lastEventAt", lastEvent == null ? null : lastEvent.toString());
        Instant finishedAt = parseTime(runRow.get("finished_at"));
        Instant pauseStarted = progress != null ? progress.pauseStarted : null;
        long pausedMs = progress != null ? progress.pausedAccumulatedMs : 0;
        Instant end;
        if (started == null || waiting(status)) {
            end = started;
        } else if (paused && pauseStarted != null) {
            end = pauseStarted;
        } else if (clockRunning) {
            end = now;
        } else if (ended != null) {
            end = ended;
        } else if (lastEvent != null) {
            end = lastEvent;
        } else {
            end = finishedAt;
        }
        long elapsed = started == null || end == null ? 0 : Math.max(0, Duration.between(started, end).minusMillis(pausedMs).toSeconds());
        body.put("startedAt", started == null ? null : started.toString());
        body.put("endedAt", ended == null ? null : ended.toString());
        body.put("clockRunning", clockRunning);
        body.put("paused", paused);
        body.put("elapsedSeconds", elapsed);
        String model = progress != null && progress.modelSnapshot != null && !progress.modelSnapshot.isBlank()
                ? progress.modelSnapshot
                : firstModel(runRow);
        body.put("estimatedCostUsd", SpendEstimator.usd(model, str(runRow.get("agent")), input, output, cached).orElse(null));
        boolean hasTokens = lastToken != null || input > 0 || output > 0 || total > 0;
        boolean streamsUsage = streamsUsage(str(runRow.get("agent")));
        boolean wroteCode = added + removed + files > 0;
        boolean watchingTokens = clockRunning && (hasTokens || streamsUsage);
        Instant tokenRef = lastToken != null ? lastToken : (streamsUsage ? started : null);
        body.put("tokensReported", hasTokens);
        body.put("eventCount", progress != null ? progress.eventCount : 0);
        body.put("rawStream", progress != null ? progress.rawText() : "");
        body.put("tokenHealth", health(watchingTokens, tokenRef, started, TOKEN_STALE, now));
        body.put("streamHealth", health(clockRunning, lastEvent, started, TOKEN_STALE, now));
        body.put("codeHealth", health(active && clockRunning, lastCode, started, CODE_STALE, now));
        body.put("secondsSinceToken", lastToken == null ? null : Duration.between(lastToken, now).toSeconds());
        body.put("secondsSinceCode", secondsSince(lastCode, started, now));
        body.put("tokenNote", tokenNote(clockRunning, hasTokens, streamsUsage, !active && wroteCode));
        return body;
    }

    public static String humanStatus(String status) {
        if (status == null) {
            return "Unknown";
        }
        return switch (status) {
            case "queued" -> "Waiting in queue";
            case "preparing" -> "Setting up a fresh workspace";
            case "agent_running" -> "Agent is working";
            case "paused" -> "Paused";
            case "evaluating" -> "Running hidden tests";
            case "succeeded" -> "Finished — tests passed";
            case "failed" -> "Finished — tests failed";
            case "cancelled" -> "Stopped";
            case "timed_out" -> "Timed out";
            case "skipped" -> "Never started";
            case "infrastructure_error" -> "Setup or tooling error";
            case "invalid" -> "Invalid run";
            default -> status.replace('_', ' ');
        };
    }

    public TokenDelta extractTokens(String line) {
        TokenUsage usage = TokenUsage.parse(line, jsonMapper);
        TokenDelta delta = new TokenDelta();
        delta.input = usage.input;
        delta.output = usage.output;
        delta.total = usage.total;
        delta.cached = usage.cached;
        delta.cumulative = usage.cumulative;
        delta.fingerprint = usage.fingerprint;
        return delta;
    }

    public String extractReadable(String line) {
        String trimmed = line == null ? "" : line.trim();
        if (!trimmed.startsWith("{")) {
            return trimmed.length() > 400 ? trimmed.substring(0, 400) : trimmed;
        }
        try {
            JsonNode node = jsonMapper.readTree(trimmed);
            String type = node.path("type").asString("");
            String subtype = node.path("subtype").asString("");
            if ("system".equals(type) && "init".equals(subtype)) {
                String model = node.path("model").asString("");
                return model.isBlank() ? "CLI connected" : "CLI connected · " + model;
            }
            if ("thinking".equals(type)) {
                String text = node.path("text").asString("").replace('\n', ' ').strip();
                if (text.isBlank()) {
                    return null;
                }
                return "Thinking · " + (text.length() > 160 ? text.substring(0, 157) + "…" : text);
            }
            if ("tool_call".equals(type) || "tool-call".equals(type)) {
                if ("completed".equals(subtype)) {
                    return null;
                }
                String tool = cursorToolSummary(node.path("tool_call"));
                return tool == null ? "tool_call" : tool;
            }
            if ("init".equals(type) || "system".equals(type) || "tool_result".equals(type) || "user".equals(type)) {
                return null;
            }
            if ("user".equals(node.path("role").asString(""))) {
                return null;
            }
            if ("tool_use".equals(type)) {
                String name = firstNonBlank(
                        node.path("tool_name").asString(""),
                        node.path("name").asString(""),
                        node.path("item").path("type").asString("tool")
                );
                if ("update_topic".equals(name)) {
                    return null;
                }
                JsonNode params = node.path("parameters");
                String detail = firstNonBlank(
                        params.path("command").asString(""),
                        params.path("file_path").asString(""),
                        params.path("path").asString(""),
                        params.path("description").asString(""),
                        node.path("item").path("command").asString("")
                );
                String summary = detail.isBlank() ? name : name + " · " + detail;
                return summary.length() > 180 ? summary.substring(0, 177) + "…" : summary;
            }
            if ("assistant".equals(type) || "message".equals(type)) {
                String assistant = assistantReadable(node);
                if (assistant != null) {
                    return assistant;
                }
            }
            if ("result".equals(type)) {
                String finalText = resultText(node);
                if (finalText != null) {
                    return finalText.length() > 500 ? finalText.substring(0, 500) + "…" : finalText;
                }
            }
            String text = firstText(node);
            if (text != null && !text.isBlank()) {
                return text.length() > 500 ? text.substring(0, 500) + "…" : text;
            }
            String itemType = node.path("item").path("type").asString("");
            if (!itemType.isBlank()) {
                String command = node.path("item").path("command").asString("");
                return command.isBlank() ? itemType : itemType + " · " + command;
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    static String health(boolean watching, Instant last, Instant started, Duration staleAfter, Instant now) {
        if (!watching) {
            return "idle";
        }
        Instant reference = last != null ? last : started;
        if (reference == null) {
            return "stale";
        }
        return Duration.between(reference, now).compareTo(staleAfter) > 0 ? "stale" : "ok";
    }

    public String extractFinalMessage(List<String> payloads) {
        if (payloads == null || payloads.isEmpty()) {
            return null;
        }
        String lastAssistant = null;
        String lastResult = null;
        for (String payload : payloads) {
            String trimmed = payload == null ? "" : payload.trim();
            if (!trimmed.startsWith("{")) {
                continue;
            }
            try {
                JsonNode node = jsonMapper.readTree(trimmed);
                String type = node.path("type").asString("");
                if ("assistant".equals(type) || ("message".equals(type) && "assistant".equals(node.path("role").asString("")))) {
                    String text = firstText(node);
                    if (text != null && !text.isBlank() && !text.startsWith("tool_use")) {
                        lastAssistant = text;
                    }
                }
                if ("result".equals(type)) {
                    String text = resultText(node);
                    if (text != null && !text.isBlank()) {
                        lastResult = text;
                    }
                }
            } catch (Exception ignored) {
                // skip malformed event lines
            }
        }
        if (lastResult != null && !lastResult.isBlank()) {
            return lastResult;
        }
        return lastAssistant;
    }

    private String assistantReadable(JsonNode node) {
        JsonNode content = node.path("message").path("content");
        if (!content.isArray()) {
            content = node.path("content");
        }
        if (!content.isArray()) {
            return null;
        }
        String text = null;
        String tool = null;
        for (JsonNode part : content) {
            String partType = part.path("type").asString("");
            if ("text".equals(partType) && part.path("text").isString() && !part.path("text").asString().isBlank()) {
                text = part.path("text").asString();
            } else if ("tool_use".equals(partType)) {
                String name = firstNonBlank(part.path("name").asString(""), "tool");
                JsonNode input = part.path("input");
                if (input == null || input.isMissingNode()) {
                    input = part.path("parameters");
                }
                String detail = firstNonBlank(
                        input.path("description").asString(""),
                        shortPath(input.path("file_path").asString("")),
                        shortPath(input.path("path").asString("")),
                        clipCommand(input.path("command").asString(""))
                );
                tool = detail.isBlank() ? name : name + " · " + detail;
            }
        }
        if (text != null) {
            return text.length() > 500 ? text.substring(0, 500) + "…" : text;
        }
        if (tool != null) {
            return tool.length() > 180 ? tool.substring(0, 177) + "…" : tool;
        }
        return null;
    }

    private static String cursorToolSummary(JsonNode toolCall) {
        if (toolCall == null || toolCall.isMissingNode() || toolCall.isNull()) {
            return null;
        }
        for (var field : toolCall.properties()) {
            String key = field.getKey();
            if (!key.endsWith("ToolCall")) {
                continue;
            }
            String name = toolLabel(key.substring(0, key.length() - "ToolCall".length()));
            JsonNode args = field.getValue().path("args");
            String detail = firstNonBlank(
                    args.path("globPattern").asString(""),
                    shortPath(args.path("path").asString("")),
                    shortPath(args.path("file_path").asString("")),
                    args.path("pattern").asString(""),
                    clipCommand(args.path("command").asString(""))
            );
            return detail.isBlank() ? name : name + " · " + detail;
        }
        return null;
    }

    private static String toolLabel(String raw) {
        if (raw == null || raw.isBlank()) {
            return "tool";
        }
        String spaced = raw.replaceAll("([a-z])([A-Z])", "$1 $2");
        return spaced.substring(0, 1).toUpperCase() + spaced.substring(1);
    }

    private static String shortPath(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static String clipCommand(String command) {
        if (command == null || command.isBlank()) {
            return "";
        }
        String one = command.replace('\n', ' ').strip();
        return one.length() > 80 ? one.substring(0, 77) + "…" : one;
    }

    private String resultText(JsonNode node) {
        String error = node.path("error").path("message").asString("");
        if (!error.isBlank()) {
            return error;
        }
        JsonNode result = node.get("result");
        if (result != null && result.isString() && !result.asString().isBlank()) {
            return result.asString();
        }
        String text = firstText(node);
        if (text != null && !text.isBlank()) {
            return text;
        }
        return null;
    }

    private String firstText(JsonNode node) {
        if (node == null) {
            return null;
        }
        JsonNode result = node.get("result");
        if (result != null && result.isString() && !result.asString().isBlank()) {
            return result.asString();
        }
        JsonNode message = node.path("message").path("content");
        String fromContent = contentText(message);
        if (fromContent != null) {
            return fromContent;
        }
        fromContent = contentText(node.get("content"));
        if (fromContent != null) {
            return fromContent;
        }
        JsonNode itemText = node.path("item").path("text");
        if (itemText.isString() && !itemText.asString().isBlank()) {
            return itemText.asString();
        }
        return null;
    }

    private String contentText(JsonNode content) {
        if (content == null || content.isNull()) {
            return null;
        }
        if (content.isString() && !content.asString().isBlank()) {
            return content.asString();
        }
        if (content.isArray()) {
            StringBuilder text = new StringBuilder();
            for (JsonNode part : content) {
                String type = part.path("type").asString("");
                if ("text".equals(type) && part.path("text").isString()) {
                    if (!text.isEmpty()) {
                        text.append('\n');
                    }
                    text.append(part.path("text").asString());
                } else if ("tool_use".equals(type) || "tool_result".equals(type)) {
                    if (!text.isEmpty()) {
                        text.append('\n');
                    }
                    String name = part.path("name").asString(part.path("tool_use_id").asString("tool"));
                    text.append(type).append(" · ").append(name);
                }
            }
            return text.isEmpty() ? null : text.toString();
        }
        return null;
    }

    private void hydrate(LiveProgress progress, String runId) {
        if (repository == null || runId == null) {
            return;
        }
        repository.findRun(runId).ifPresent(row -> {
            progress.inputTokens = Math.max(progress.inputTokens, asLong(row.get("live_input_tokens")));
            progress.outputTokens = Math.max(progress.outputTokens, asLong(row.get("live_output_tokens")));
            progress.totalTokens = Math.max(progress.totalTokens, asLong(row.get("live_total_tokens")));
            progress.cachedTokens = Math.max(progress.cachedTokens, asLong(row.get("live_cached_tokens")));
            progress.linesAdded = Math.max(progress.linesAdded, asInt(row.get("live_lines_added")));
            progress.linesRemoved = Math.max(progress.linesRemoved, asInt(row.get("live_lines_removed")));
            progress.filesChanged = Math.max(progress.filesChanged, asInt(row.get("live_files_changed")));
            if (progress.preview.isEmpty()) {
                String preview = str(row.get("live_preview"));
                if (preview != null && !preview.isBlank()) {
                    progress.preview.append(preview);
                }
            }
            Instant tokenAt = parseTime(row.get("last_token_at"));
            Instant codeAt = parseTime(row.get("last_code_at"));
            Instant eventAt = parseTime(row.get("last_event_at"));
            String rowStatus = str(row.get("status"));
            if ("paused".equals(rowStatus)) {
                progress.paused = true;
                progress.status = rowStatus;
            }
            Instant started = firstTime(row.get("agent_started_at"), waiting(rowStatus) ? null : row.get("started_at"));
            Instant ended = parseTime(row.get("agent_ended_at"));
            if (tokenAt != null) {
                progress.lastTokenAt = tokenAt;
            }
            if (codeAt != null) {
                progress.lastCodeAt = codeAt;
            }
            if (eventAt != null) {
                progress.lastEventAt = eventAt;
            }
            if (progress.startedAt == null && started != null) {
                progress.startedAt = started;
            }
            if (progress.endedAt == null && ended != null) {
                progress.endedAt = ended;
            }
            if (progress.modelSnapshot == null) {
                String snapshot = firstModel(row);
                if (snapshot != null) {
                    progress.modelSnapshot = snapshot;
                }
            }
            String note = str(row.get("last_activity_note"));
            if (note != null && !note.isBlank()) {
                progress.activityNote = note;
            }
        });
    }

    private void persist(LiveProgress progress, boolean force) {
        if (repository == null) {
            return;
        }
        Instant now = Instant.now();
        Instant previous = lastPersist.get(progress.runId);
        if (!force && previous != null && Duration.between(previous, now).toMillis() < 800) {
            return;
        }
        lastPersist.put(progress.runId, now);
        Map<String, Object> fields = new LinkedHashMap<>();
        synchronized (progress) {
            fields.put("live_input_tokens", progress.inputTokens);
            fields.put("live_output_tokens", progress.outputTokens);
            fields.put("live_total_tokens", progress.totalTokens);
            fields.put("live_cached_tokens", progress.cachedTokens);
            fields.put("live_lines_added", progress.linesAdded);
            fields.put("live_lines_removed", progress.linesRemoved);
            fields.put("live_files_changed", progress.filesChanged);
            fields.put("live_preview", progress.previewText());
            fields.put("last_token_at", progress.lastTokenAt == null ? null : progress.lastTokenAt.toString());
            fields.put("last_code_at", progress.lastCodeAt == null ? null : progress.lastCodeAt.toString());
            fields.put("last_event_at", progress.lastEventAt == null ? null : progress.lastEventAt.toString());
            fields.put("last_activity_note", progress.activityNote);
            fields.put("agent_started_at", progress.startedAt == null ? null : progress.startedAt.toString());
            fields.put("agent_ended_at", progress.endedAt == null ? null : progress.endedAt.toString());
            if (progress.modelSnapshot != null && !progress.modelSnapshot.isBlank()) {
                fields.put("model_snapshot", progress.modelSnapshot);
            }
        }
        repository.updateRun(progress.runId, fields);
    }

    public void markPromptSent(String runId) {
        LiveProgress progress = start(runId, RunStatus.AGENT_RUNNING.id());
        synchronized (progress) {
            if (waiting(progress.status) || progress.status == null) {
                progress.status = RunStatus.AGENT_RUNNING.id();
                progress.activityNote = humanStatus(progress.status);
            }
            if (progress.startedAt == null) {
                progress.startedAt = Instant.now();
            }
            progress.lastEventAt = Instant.now();
        }
        persist(progress, true);
    }

    public Long markAgentFinished(String runId) {
        LiveProgress progress = live.get(runId);
        if (progress == null) return null;
        long activeMillis;
        synchronized (progress) {
            if (progress.startedAt == null) return null;
            if (progress.endedAt == null) progress.endedAt = Instant.now();
            Instant activeEnd = progress.pauseStarted == null ? progress.endedAt : progress.pauseStarted;
            activeMillis = Math.max(0, Duration.between(progress.startedAt, activeEnd).toMillis() - progress.pausedAccumulatedMs);
        }
        persist(progress, true);
        return activeMillis;
    }

    static void applyStatus(LiveProgress progress, String status) {
        progress.status = status;
        if (afterAgent(status) && progress.startedAt != null && progress.endedAt == null) {
            progress.endedAt = Instant.now();
        }
    }

    public void setPaused(String runId, boolean paused, String previousStatus) {
        LiveProgress progress = start(runId, paused ? RunStatus.PAUSED.id() : previousStatus);
        synchronized (progress) {
            if (paused) {
                if (!progress.paused) {
                    progress.paused = true;
                    progress.pauseStarted = Instant.now();
                    if (previousStatus != null && !previousStatus.isBlank() && !"paused".equals(previousStatus)) {
                        progress.pausedFrom = previousStatus;
                    }
                    if (progress.pausedFrom == null) {
                        progress.pausedFrom = progress.status;
                    }
                    progress.status = RunStatus.PAUSED.id();
                    progress.activityNote = "Paused";
                }
            } else if (progress.paused) {
                if (progress.pauseStarted != null) {
                    progress.pausedAccumulatedMs += Math.max(0, Duration.between(progress.pauseStarted, Instant.now()).toMillis());
                }
                progress.paused = false;
                progress.pauseStarted = null;
                String next = previousStatus != null && !previousStatus.isBlank() ? previousStatus : progress.pausedFrom;
                progress.status = next == null || next.isBlank() || "paused".equals(next) ? RunStatus.AGENT_RUNNING.id() : next;
                progress.activityNote = humanStatus(progress.status);
            }
        }
        persist(progress, true);
    }

    public String pausedFrom(String runId) {
        LiveProgress progress = live.get(runId);
        if (progress == null) {
            return null;
        }
        synchronized (progress) {
            return progress.pausedFrom;
        }
    }

    static boolean waiting(String status) {
        return status == null || "queued".equals(status) || "preparing".equals(status);
    }

    static boolean afterAgent(String status) {
        return !waiting(status) && !"agent_running".equals(status) && !"paused".equals(status);
    }

    static String firstModel(Map<String, Object> row) {
        if (row == null) {
            return null;
        }
        String snapshot = strStatic(row.get("model_snapshot"));
        if (snapshot != null && !snapshot.isBlank() && !"null".equals(snapshot) && !"auto".equalsIgnoreCase(snapshot)) {
            return snapshot;
        }
        String model = strStatic(row.get("model"));
        if (model == null || model.isBlank() || "null".equals(model) || "auto".equalsIgnoreCase(model)) {
            return null;
        }
        return model;
    }

    private Instant firstTime(Object preferred, Object fallback) {
        Instant first = parseTime(preferred);
        return first != null ? first : parseTime(fallback);
    }

    private static String strStatic(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    static boolean streamsUsage(String agent) {
        return "claude-code".equals(agent);
    }

    static String tokenNote(boolean watching, boolean hasTokens, boolean streamsUsage) {
        return tokenNote(watching, hasTokens, streamsUsage, false);
    }

    static String tokenNote(boolean watching, boolean hasTokens, boolean streamsUsage, boolean stoppedBeforeUsage) {
        if (hasTokens) {
            return null;
        }
        if (stoppedBeforeUsage) {
            return "CLI stopped before it reported usage";
        }
        if (!watching) {
            return "no token counts were reported";
        }
        if (!streamsUsage) {
            return "this CLI reports usage when the run finishes";
        }
        return "no tokens yet";
    }

    private Instant parseTime(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        if (text.isBlank() || "null".equals(text)) {
            return null;
        }
        try {
            return Instant.parse(text);
        } catch (Exception e) {
            return null;
        }
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return 0;
    }

    private int asInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return 0;
    }

    private Long secondsSince(Instant last, Instant started, Instant now) {
        Instant reference = last != null ? last : started;
        if (reference == null) {
            return null;
        }
        return Duration.between(reference, now).toSeconds();
    }

    private String summarize(String readable) {
        String one = readable.replace('\n', ' ').strip();
        return one.length() > 120 ? one.substring(0, 117) + "…" : one;
    }

    public static final class TokenDelta {
        long input;
        long output;
        long total;
        long cached;
        boolean cumulative;
        String fingerprint = "";

        boolean sawUsage() {
            return input > 0 || output > 0 || total > 0;
        }
    }
}
