package io.github.lizeraes.alb.eval.perf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Explicit per-language optimized-runtime track. Default/out-of-the-box
 * measurements get none of these flags.
 */
public final class DocumentedRuntimes {

    private static final Map<String, Boolean> PROBES = new ConcurrentHashMap<>();

    private DocumentedRuntimes() {
    }

    public static Map<String, String> env(String languageId, String track) {
        if (!"optimized_runtime".equals(track)) {
            return Map.of();
        }
        return switch (languageId == null ? "" : languageId) {
            case "java" -> javaOptimized();
            case "python" -> pythonOptimized();
            case "typescript" -> nodeOptimized();
            default -> Map.of();
        };
    }

    public static String rewriteCommand(String languageId, String track, String command) {
        if (command == null || !"optimized_runtime".equals(track)) {
            return command;
        }
        if ("python".equals(languageId) && pypyAvailable() && command.startsWith("python3 ")) {
            return "pypy3 " + command.substring("python3 ".length());
        }
        return command;
    }

    public static String label(String languageId, String track) {
        if (!"optimized_runtime".equals(track)) {
            return switch (languageId == null ? "" : languageId) {
                case "java" -> "Default HotSpot";
                case "python" -> "Default CPython";
                case "typescript" -> "Default Node.js";
                default -> "Default runtime";
            };
        }
        return switch (languageId == null ? "" : languageId) {
            case "java" -> javaLeydenAvailable()
                    ? "HotSpot + Parallel GC, CDS, Leyden AOT flags"
                    : "HotSpot + Parallel GC and CDS";
            case "python" -> pypyAvailable() ? "PyPy3" : "CPython -O";
            case "typescript" -> "Node compile cache and V8 heap";
            default -> "Documented optimized runtime";
        };
    }

    public static Map<String, Object> catalog() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("java", List.of(
                Map.of("track", "out_of_the_box", "runtime", "Default HotSpot"),
                Map.of("track", "optimized_runtime", "runtime", label("java", "optimized_runtime")),
                Map.of("track", "agent_optimized", "runtime", "Same harness; agent may use virtual threads, primitives, GC-aware allocation")
        ));
        body.put("python", List.of(
                Map.of("track", "out_of_the_box", "runtime", "Default CPython"),
                Map.of("track", "optimized_runtime", "runtime", label("python", "optimized_runtime")),
                Map.of("track", "agent_optimized", "runtime", "Same harness; agent may use arrays, multiprocessing, or asyncio")
        ));
        body.put("typescript", List.of(
                Map.of("track", "out_of_the_box", "runtime", "Default Node.js"),
                Map.of("track", "optimized_runtime", "runtime", label("typescript", "optimized_runtime")),
                Map.of("track", "agent_optimized", "runtime", "Same harness; agent may use async I/O or worker threads")
        ));
        return body;
    }

    private static Map<String, String> javaOptimized() {
        Map<String, String> env = new LinkedHashMap<>();
        StringBuilder flags = new StringBuilder("-XX:+UseParallelGC -XX:+AlwaysPreTouch -Xshare:auto");
        if (javaLeydenAvailable()) {
            flags.append(" -XX:+UnlockExperimentalVMOptions -XX:AOTMode=on");
        }
        env.put("JAVA_TOOL_OPTIONS", flags.toString());
        return env;
    }

    private static Map<String, String> pythonOptimized() {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("PYTHONOPTIMIZE", "1");
        env.put("PYTHONHASHSEED", "0");
        return env;
    }

    private static Map<String, String> nodeOptimized() {
        Map<String, String> env = new LinkedHashMap<>();
        Path cache = Path.of(System.getProperty("java.io.tmpdir"), "alb-node-compile-cache");
        try {
            Files.createDirectories(cache);
        } catch (Exception ignored) {
            // cache dir is best-effort
        }
        env.put("NODE_COMPILE_CACHE", cache.toString());
        env.put("NODE_OPTIONS", "--max-old-space-size=4096");
        return env;
    }

    static boolean pypyAvailable() {
        return PROBES.computeIfAbsent("pypy3", key -> executableOnPath("pypy3"));
    }

    static boolean javaLeydenAvailable() {
        return PROBES.computeIfAbsent("leyden", key -> probeJavaFlag("AOTMode"));
    }

    private static boolean executableOnPath(String name) {
        String path = System.getenv("PATH");
        if (path == null) {
            return false;
        }
        for (String dir : path.split(java.io.File.pathSeparator)) {
            if (Files.isExecutable(Path.of(dir, name))) {
                return true;
            }
        }
        return false;
    }

    private static boolean probeJavaFlag(String name) {
        try {
            Process process = new ProcessBuilder("java", "-XX:+UnlockExperimentalVMOptions", "-XX:+PrintFlagsFinal", "-version")
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes());
            process.waitFor();
            return output.contains(name);
        } catch (Exception e) {
            return false;
        }
    }
}
