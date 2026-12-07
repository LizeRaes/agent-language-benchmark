package io.github.lizeraes.alb.eval;

import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Component
public class DiffService {

    private static final List<String> SOURCE_PATHSPEC = List.of(
            "--", ".",
            ":(exclude)target",
            ":(exclude)node_modules",
            ":(exclude)dist",
            ":(exclude)build",
            ":(exclude)**/*.class",
            ":(exclude)**/*.pyc",
            ":(exclude)**/__pycache__",
            ":(exclude)**/surefire-reports"
    );

    public DiffStats capture(Path workspace) {
        return capture(workspace, true);
    }

    public DiffStats capture(Path workspace, boolean includeFullDiff) {
        run(workspace, List.of("git", "add", "-N", "."));
        String diff = run(workspace, git("diff", "--stat", "HEAD"));
        String numstat = run(workspace, git("diff", "--numstat", "HEAD"));
        int added = 0;
        int removed = 0;
        int files = 0;
        for (String line : numstat.split("\n")) {
            String[] parts = line.split("\\s+");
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
        if (normalized.startsWith("a/") || normalized.startsWith("b/")) {
            normalized = normalized.substring(2);
        }
        return normalized.contains("/target/") || normalized.startsWith("target/")
                || normalized.contains("/node_modules/") || normalized.startsWith("node_modules/")
                || normalized.contains("/dist/") || normalized.startsWith("dist/")
                || normalized.contains("/build/")
                || normalized.contains("/__pycache__/")
                || normalized.contains("/surefire-reports/")
                || normalized.endsWith(".class")
                || normalized.endsWith(".pyc")
                || normalized.endsWith(".jar");
    }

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
        command.addAll(SOURCE_PATHSPEC);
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
