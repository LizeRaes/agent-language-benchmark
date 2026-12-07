package io.github.lizeraes.alb.agent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public final class ExecutableProbe {

    private ExecutableProbe() {
    }

    public static Optional<Path> findOnPath(String... names) {
        String path = System.getenv("PATH");
        if (path == null) {
            return Optional.empty();
        }
        String[] dirs = path.split(System.getProperty("path.separator"));
        for (String name : names) {
            for (String dir : dirs) {
                Path candidate = Path.of(dir, name);
                if (Files.isExecutable(candidate)) {
                    return Optional.of(candidate);
                }
            }
            Path homeLocal = Path.of(System.getProperty("user.home"), ".local", "bin", name);
            if (Files.isExecutable(homeLocal)) {
                return Optional.of(homeLocal);
            }
        }
        return Optional.empty();
    }

    public static String runText(Path executable, List<String> args, long timeoutSeconds) {
        return runText(executable, args, timeoutSeconds, Map.of());
    }

    public static String runText(Path executable, List<String> args, long timeoutSeconds, Map<String, String> extraEnv) {
        try {
            ProcessBuilder builder = new ProcessBuilder();
            builder.command().add(executable.toString());
            builder.command().addAll(args);
            if (extraEnv != null && !extraEnv.isEmpty()) {
                builder.environment().putAll(extraEnv);
            }
            builder.redirectErrorStream(true);
            Process process = builder.start();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return "";
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!out.isEmpty()) {
                        out.append('\n');
                    }
                    out.append(line);
                }
                return out.toString().trim();
            }
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }
}
