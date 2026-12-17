package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.config.AlbProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class EnvironmentManifest {

    private final AlbProperties properties;

    public EnvironmentManifest(AlbProperties properties) {
        this.properties = properties;
    }

    public Map<String, Object> capture() {
        Map<String, Object> env = new LinkedHashMap<>();
        env.put("benchmarkVersion", properties.getVersion());
        String revision = version("git", "rev-parse", "HEAD");
        if (revision.matches("[0-9a-f]{40,64}")) {
            env.put("frameworkRevision", revision);
            env.put("frameworkWorkingTree", version("git", "status", "--porcelain", "--untracked-files=no").isEmpty() ? "clean" : "modified");
        }
        env.put("osName", System.getProperty("os.name"));
        env.put("osVersion", System.getProperty("os.version"));
        env.put("osArch", System.getProperty("os.arch"));
        env.put("javaVersion", System.getProperty("java.version"));
        String compiler = version("javac", "-version");
        if (compiler.startsWith("javac ")) env.put("jdkVersion", compiler.substring("javac ".length()).strip());
        env.put("javaVendor", System.getProperty("java.vendor"));
        env.put("userLanguage", System.getProperty("user.language"));
        env.put("availableProcessors", Runtime.getRuntime().availableProcessors());
        env.put("maxMemoryBytes", Runtime.getRuntime().maxMemory());
        env.put("hostPhysicalMemoryBytes", physicalMemoryBytes());
        env.put("cpuModel", cpuModel());
        env.put("pythonVersion", version("python3", "--version"));
        env.put("pypyVersion", version("pypy3", "--version"));
        env.put("nodeVersion", version("node", "--version"));
        env.put("gitVersion", version("git", "--version"));
        env.put("dockerVersion", version("docker", "--version"));
        env.put("mavenVersion", version("mvn", "-version"));
        return env;
    }

    private long physicalMemoryBytes() {
        try {
            if (java.nio.file.Files.isRegularFile(java.nio.file.Path.of("/proc/meminfo"))) {
                for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of("/proc/meminfo"))) {
                    if (line.startsWith("MemTotal:")) {
                        return Long.parseLong(line.split("\\s+")[1]) * 1024L;
                    }
                }
            }
            String output = version("sysctl", "-n", "hw.memsize");
            return Long.parseLong(output.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private String cpuModel() {
        try {
            if (java.nio.file.Files.isRegularFile(java.nio.file.Path.of("/proc/cpuinfo"))) {
                for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of("/proc/cpuinfo"))) {
                    if (line.startsWith("model name")) {
                        int colon = line.indexOf(':');
                        return colon < 0 ? line.trim() : line.substring(colon + 1).trim();
                    }
                }
            }
            return version("sysctl", "-n", "machdep.cpu.brand_string");
        } catch (Exception e) {
            return "unavailable";
        }
    }

    private String version(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes()).trim();
            process.waitFor();
            int newline = output.indexOf('\n');
            return io.github.lizeraes.alb.security.SecretRedactor.redact(newline > 0 ? output.substring(0, newline) : output);
        } catch (Exception e) {
            return "unavailable";
        }
    }
}
