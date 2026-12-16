package io.github.lizeraes.alb.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Reads {@code .env} from the repo (walking up from the working directory).
 * Values in the file win over the process environment. The file is re-read on
 * every lookup so a key saved after dashboard start is used on the next Live
 * test or run — no restart.
 */
public final class DotenvLoader {

    private static final Map<String, String> FILE_VALUES = new LinkedHashMap<>();
    private static Path explicitFile;
    private static int generation;
    private static String snapshot = "";

    private DotenvLoader() {
    }

    public static synchronized void load() {
        explicitFile = null;
        refresh();
    }

    public static synchronized void load(Path file) {
        explicitFile = file;
        refresh();
    }

    public static synchronized String get(String key) {
        refresh();
        String fromFile = FILE_VALUES.get(key);
        if (fromFile != null && !fromFile.isBlank()) {
            return fromFile;
        }
        String env = System.getenv(key);
        if (env != null && !env.isBlank()) {
            return env;
        }
        return null;
    }

    public static synchronized Map<String, String> values() {
        refresh();
        Map<String, String> values = new LinkedHashMap<>(System.getenv());
        values.putAll(FILE_VALUES);
        return values;
    }

    public static Optional<String> optional(String key) {
        return Optional.ofNullable(get(key)).filter(v -> !v.isBlank());
    }

    public static boolean isSet(String key) {
        return optional(key).isPresent();
    }

    /**
     * Bumps when {@code .env} contents change so callers can drop stale live-test results.
     */
    public static synchronized int generation() {
        refresh();
        return generation;
    }

    static synchronized void resetForTest() {
        FILE_VALUES.clear();
        explicitFile = null;
        generation = 0;
        snapshot = "";
    }

    private static synchronized void refresh() {
        FILE_VALUES.clear();
        Path file = explicitFile != null ? explicitFile : discoverEnvFile();
        if (file != null && Files.isRegularFile(file)) {
            readFile(file);
        }
        String snap = snapshotOf(FILE_VALUES);
        if (!snap.equals(snapshot)) {
            generation++;
            snapshot = snap;
        }
    }

    private static Path discoverEnvFile() {
        Path dir = Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        for (int i = 0; i < 6 && dir != null; i++) {
            Path candidate = dir.resolve(".env");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        Path cwd = Path.of(".env");
        return Files.isRegularFile(cwd) ? cwd : null;
    }

    private static void readFile(Path file) {
        try {
            for (String raw : Files.readAllLines(file)) {
                parseLine(raw).ifPresent(entry -> FILE_VALUES.put(entry[0], entry[1]));
            }
        } catch (IOException ignored) {
            // Missing or unreadable .env is not fatal; adapters report auth status.
        }
    }

    private static String snapshotOf(Map<String, String> values) {
        return values.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + "=" + Integer.toHexString(entry.getValue().hashCode()))
                .collect(Collectors.joining("|"));
    }

    static Optional<String[]> parseLine(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String line = raw.trim();
        if (line.isEmpty() || line.startsWith("#")) {
            return Optional.empty();
        }
        if (line.regionMatches(true, 0, "export ", 0, 7)) {
            line = line.substring(7).trim();
        }
        int eq = line.indexOf('=');
        if (eq <= 0) {
            return Optional.empty();
        }
        String key = line.substring(0, eq).trim();
        String value = unquote(line.substring(eq + 1).trim());
        if (key.isEmpty() || value.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new String[] {key, value});
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }
}
