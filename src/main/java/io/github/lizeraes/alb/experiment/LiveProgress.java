package io.github.lizeraes.alb.experiment;

import java.time.Instant;

public final class LiveProgress {
    public String runId;
    public String status;
    public Instant startedAt;
    public Instant endedAt;
    public boolean paused;
    public String pausedFrom;
    public Instant pauseStarted;
    public long pausedAccumulatedMs;
    public Instant lastEventAt;
    public Instant lastTokenAt;
    public Instant lastCodeAt;
    public long inputTokens;
    public long outputTokens;
    public long totalTokens;
    public long cachedTokens;
    public int linesAdded;
    public int linesRemoved;
    public int filesChanged;
    public String activityNote;
    public String lastUsageFingerprint;
    public String modelSnapshot;
    public int eventCount;
    public final StringBuilder preview = new StringBuilder();
    public final StringBuilder raw = new StringBuilder();

    public synchronized void appendPreview(String chunk) {
        if (chunk == null || chunk.isBlank()) {
            return;
        }
        String stripped = chunk.strip();
        if (stripped.startsWith("Thinking ·") && replaceLastLineIfPrefix("Thinking ·", stripped)) {
            trim(preview, 8000);
            return;
        }
        if (!preview.isEmpty()) {
            preview.append('\n');
        }
        preview.append(stripped);
        trim(preview, 8000);
    }

    public synchronized void appendRaw(String line) {
        eventCount++;
        if (line == null || line.isBlank()) {
            return;
        }
        String compact = line.length() > 800 ? line.substring(0, 800) + "…" : line;
        if (!raw.isEmpty()) {
            raw.append('\n');
        }
        raw.append(compact);
        trim(raw, 16000);
    }

    public synchronized String previewText() {
        return preview.toString();
    }

    public synchronized String rawText() {
        return raw.toString();
    }

    private boolean replaceLastLineIfPrefix(String prefix, String replacement) {
        if (preview.isEmpty()) {
            return false;
        }
        int lastNl = preview.lastIndexOf("\n");
        String last = lastNl < 0 ? preview.toString() : preview.substring(lastNl + 1);
        if (!last.startsWith(prefix)) {
            return false;
        }
        if (lastNl < 0) {
            preview.setLength(0);
        } else {
            preview.setLength(lastNl + 1);
        }
        preview.append(replacement);
        return true;
    }

    private static void trim(StringBuilder buffer, int max) {
        if (buffer.length() > max) {
            buffer.delete(0, buffer.length() - max);
        }
    }
}
