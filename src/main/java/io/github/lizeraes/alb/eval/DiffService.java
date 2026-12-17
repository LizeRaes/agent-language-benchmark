package io.github.lizeraes.alb.eval;

import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.List;

@Component
public class DiffService {

    private static final List<String> NOISE_DIRECTORIES = List.of("target", "node_modules", "dist", "build",
            "__pycache__", ".venv", "surefire-reports", ".maven-cache", ".m2", ".gradle", ".npm", ".pytest_cache", ".ruff_cache");
    private static final List<String> NOISE_EXTENSIONS = List.of(".class", ".pyc", ".jar", ".wasm");
    private static final Pattern HUNK = Pattern.compile("^@@ -[0-9]+(?:,([0-9]+))? \\+[0-9]+(?:,([0-9]+))? @@.*");

    public DiffStats capture(Path workspace) {
        return capture(workspace, true);
    }

    public DiffStats capture(Path workspace, boolean includeFullDiff) {
        run(workspace, git("add", "-N"));
        String diff = run(workspace, git("diff", "--stat", "HEAD"));
        String numstat = run(workspace, git("diff", "--numstat", "HEAD"));
        int added = 0;
        int removed = 0;
        int files = 0;
        for (String line : numstat.split("\n")) {
            String[] parts = line.split("\\t", 3);
            if (parts.length >= 3 && !noisePath(parts[parts.length - 1])) {
                added += parse(parts[0]);
                removed += parse(parts[1]);
                files++;
            }
        }
        String full = includeFullDiff ? dropNoise(run(workspace, git("diff", "HEAD"))) : "";
        return new DiffStats(added, removed, files, full, diff);
    }

    static boolean noisePath(String path) {
        if (path == null || path.isBlank() || "/dev/null".equals(path)) {
            return false;
        }
        String normalized = path.replace('\\', '/');
        return java.util.Arrays.stream(normalized.split("/")).anyMatch(NOISE_DIRECTORIES::contains)
                || NOISE_EXTENSIONS.stream().anyMatch(normalized::endsWith);
    }

    /** Repair saved metrics only when the patch contains excluded files and complete source hunks. */
    static Optional<PatchCounts> historicalCounts(Path patch) throws IOException {
        int added = 0, removed = 0, files = 0, oldLeft = 0, newLeft = 0;
        boolean sawNoise = false;
        boolean source = false;
        try (BufferedReader reader = Files.newBufferedReader(patch)) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.startsWith("diff --git ")) {
                    if (oldLeft != 0 || newLeft != 0) return Optional.empty();
                    String path = pathOf(line);
                    if (path.isBlank()) return Optional.empty();
                    source = !noisePath(path);
                    if (source) files++;
                    else sawNoise = true;
                } else if (source && line.startsWith("@@ ")) {
                    if (oldLeft != 0 || newLeft != 0) return Optional.empty();
                    var header = HUNK.matcher(line);
                    if (!header.matches()) return Optional.empty();
                    oldLeft = header.group(1) == null ? 1 : Integer.parseInt(header.group(1));
                    newLeft = header.group(2) == null ? 1 : Integer.parseInt(header.group(2));
                } else if (source && (oldLeft != 0 || newLeft != 0) && !line.isEmpty()) {
                    switch (line.charAt(0)) {
                        case '+' -> { added++; newLeft--; }
                        case '-' -> { removed++; oldLeft--; }
                        case ' ' -> { oldLeft--; newLeft--; }
                        case '\\' -> { }
                        default -> { return Optional.empty(); }
                    }
                    if (oldLeft < 0 || newLeft < 0) return Optional.empty();
                }
            }
        }
        return sawNoise && oldLeft == 0 && newLeft == 0 ? Optional.of(new PatchCounts(added, removed, files)) : Optional.empty();
    }

    record PatchCounts(int added, int removed, int files) {}

    static String dropNoise(String fullDiff) {
        if (fullDiff == null || fullDiff.isBlank()) {
            return "";
        }
        String[] files = fullDiff.split("(?m)^diff --git ");
        StringBuilder kept = new StringBuilder();
        for (String file : files) {
            if (file.isBlank()) {
                continue;
            }
            String block = file.startsWith("diff --git ") ? file : "diff --git " + file;
            if (noisePath(pathOf(block))) {
                continue;
            }
            kept.append(block);
            if (!block.endsWith("\n")) {
                kept.append('\n');
            }
        }
        return kept.toString();
    }

    static String pathOf(String block) {
        String plus = lineStarting(block, "+++ ");
        if (plus != null && !plus.equals("/dev/null") && !plus.equals("b/dev/null")) {
            return stripPrefix(plus);
        }
        String minus = lineStarting(block, "--- ");
        if (minus != null && !minus.equals("/dev/null") && !minus.equals("a/dev/null")) {
            return stripPrefix(minus);
        }
        int git = block.indexOf("diff --git ");
        if (git >= 0) {
            String line = block.substring(git + 11, indexOrEnd(block, '\n', git + 11)).trim();
            int b = line.lastIndexOf(" b/");
            if (b >= 0) {
                return line.substring(b + 3);
            }
        }
        return "";
    }

    private static String lineStarting(String block, String prefix) {
        int at = block.indexOf("\n" + prefix);
        if (at < 0 && block.startsWith(prefix)) {
            at = -1;
            return stripPrefix(block.substring(prefix.length(), indexOrEnd(block, '\n', prefix.length())).trim());
        }
        if (at < 0) {
            return null;
        }
        int start = at + 1 + prefix.length();
        return block.substring(start, indexOrEnd(block, '\n', start)).trim();
    }

    private static String stripPrefix(String path) {
        if (path.startsWith("a/") || path.startsWith("b/")) {
            return path.substring(2);
        }
        return path;
    }

    private static int indexOrEnd(String text, char ch, int from) {
        int at = text.indexOf(ch, from);
        return at < 0 ? text.length() : at;
    }

    private List<String> git(String... args) {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(args));
        command.add("--");
        command.add(".");
        NOISE_DIRECTORIES.forEach(name -> command.add(":(exclude,glob)**/" + name + "/**"));
        NOISE_EXTENSIONS.forEach(suffix -> command.add(":(exclude,glob)**/*" + suffix));
        return command;
    }

    private int parse(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String run(Path workspace, List<String> command) {
        try {
            Process process = new ProcessBuilder(command)
                    .directory(workspace.toFile())
                    .redirectErrorStream(true)
                    .start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    out.append(line).append('\n');
                }
            }
            process.waitFor();
            return out.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public record DiffStats(int linesAdded, int linesRemoved, int filesChanged, String fullDiff, String stat) {
    }
}
