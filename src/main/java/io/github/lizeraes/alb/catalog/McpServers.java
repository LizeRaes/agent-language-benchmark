package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.security.SecretRedactor;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.DataInputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

@Component
public class McpServers implements DisposableBean {
    public record Binding(String name, String url, String jar, String jarSha256, List<ToolingSettings.Tool> tools,
                          String launchFingerprint) {
        public String codexId() {
            return "alb_" + name.replaceAll("[^a-zA-Z0-9_-]", "_");
        }
    }

    public record Catalog(List<String> directories, List<String> jars) {}
    public record Status(String url, boolean managed, String log) {}
    private static final String MODERN_PROTOCOL = "2026-07-28";
    private record Running(Process process, Binding binding, Path log) {}

    private final List<Path> directories;
    private final Path logs;
    private final ToolingSettings settings;
    private final JsonMapper json;
    private final int dashboardPort;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final Map<Integer, Running> children = new LinkedHashMap<>();

    private final Set<Integer> modernPorts = new java.util.HashSet<>();

    public McpServers(AlbProperties properties, ToolingSettings settings, JsonMapper json,
                      @Value("${server.port:8085}") int dashboardPort) {
        directories = List.of(properties.getMcpDir().toAbsolutePath().normalize());
        logs = properties.getPrivateDir().resolve("mcp-logs");
        this.settings = settings;
        this.json = json;
        this.dashboardPort = dashboardPort;
    }

    public Catalog catalog() {
        var jars = new java.util.TreeSet<String>();
        for (Path directory : directories) {
            if (!Files.isDirectory(directory)) continue;
            try (var entries = Files.list(directory)) {
                entries.filter(McpServers::regularJar).map(file -> file.getFileName().toString()).forEach(jars::add);
            } catch (IOException error) {
                throw new IllegalStateException("Could not list the MCP JAR folder", error);
            }
        }
        return new Catalog(directories.stream().map(Path::toString).toList(), List.copyOf(jars));
    }

    public Binding resolve(LanguageId language, String name) {
        return binding(server(language, name));
    }

    public String displayName(LanguageId language, String name) {
        var settings = this.settings.read().get(language.id());
        if (settings == null) return name;
        return settings.mcpServers().stream().filter(server -> name.equals(server.name()))
                .map(server -> Objects.toString(server.displayName(), name)).filter(label -> !label.isBlank())
                .findFirst().orElse(name);
    }

    private ToolingSettings.Server server(LanguageId language, String name) {
        var options = settings.read().get(language.id());
        if (options != null) {
            for (var server : options.mcpServers()) {
                if (server.name().equals(name)) return server;
            }
        }
        throw new IllegalArgumentException("Save the MCP server settings first.");
    }

    private Binding binding(ToolingSettings.Server server) {
        return switch (server.transport()) {
            case "http" -> new Binding(server.name(), validateEndpoint(server.url()).toString(), null, null, server.tools(), null);
            case "jar" -> new Binding(server.name(), localEndpoint(server.port(), server.path()).toString(), server.jar(),
                    hash(jar(server.jar())), server.tools(), hashText(SecretRedactor.redact(json.writeValueAsString(
                            List.of(server.arguments(), server.environment())))));
            default -> throw new IllegalArgumentException("Select a local JAR or Streamable HTTP MCP server.");
        };
    }

    public Status startAndTest(LanguageId language, String name) {
        var server = server(language, name);
        var binding = binding(server);
        Running child = binding.jar() == null ? null : start(server, binding);
        try {
            boolean modern = test(binding, child == null ? Duration.ofSeconds(3) : Duration.ofSeconds(18));
            if (modern && child != null) {
                synchronized (this) {
                    if (children.get(server.port()) == child) modernPorts.add(server.port());
                }
            }
        } catch (RuntimeException failure) {
            String log = child == null ? "" : " Startup log: " + child.log();
            throw new IllegalStateException(failure.getMessage() + log, failure);
        }
        return new Status(binding.url(), child != null, child == null ? null : child.log().toString());
    }

    private synchronized Running start(ToolingSettings.Server server, Binding binding) {
        int port = server.port();
        var previous = children.get(port);
        if (previous != null && previous.process().isAlive()) {
            if (!previous.binding().equals(binding)) {
                throw new IllegalStateException("Stop the current MCP server on port " + port + " before changing its configuration.");
            }
            return previous;
        }
        modernPorts.remove(port);
        URI endpoint = URI.create(binding.url());
        assertFree(port);
        Path binary = jar(binding.jar());
        if (!hash(binary).equals(binding.jarSha256())) throw new IllegalStateException("The MCP JAR changed. Try starting it again.");
        String alternateJava = System.getenv("ALB_MCP_JAVA");
        Path javaBinary = Path.of(System.getProperty("java.home"), "bin", "java");
        if (alternateJava == null || alternateJava.isBlank()) {
            checkMainClassVersion(binary);
        } else {
            javaBinary = Path.of(alternateJava);
            if (!javaBinary.isAbsolute() || !Files.isExecutable(javaBinary)) {
                throw new IllegalStateException("Set ALB_MCP_JAVA to the absolute path of an executable java binary.");
            }
        }
        List<String> command = new ArrayList<>(List.of(
                javaBinary.toString(),
                "-Dserver.port=" + port, "-Dserver.address=127.0.0.1", "-jar", binary.toString()));
        server.arguments().lines().filter(line -> !line.isBlank()).map(line ->
                line.replace("{port}", Integer.toString(port)).replace("{host}", endpoint.getHost())).forEach(command::add);
        try {
            Files.createDirectories(logs);
            Path log = Files.createTempFile(logs, "mcp-" + port + "-", ".log");
            var process = new ProcessBuilder(command).directory(binary.getParent().toFile())
                    .redirectErrorStream(true).redirectOutput(log.toFile());
            var environment = process.environment();
            environment.clear();
            for (String key : List.of("HOME", "PATH", "LANG", "LC_ALL", "TMPDIR")) {
                String value = System.getenv(key);
                if (value != null) environment.put(key, value);
            }
            server.environment().lines().map(String::strip).filter(key -> key.matches("[A-Z_][A-Z0-9_]*")).forEach(key -> {
                String value = System.getenv(key);
                if (value != null) environment.put(key, value);
            });
            environment.put("PORT", Integer.toString(port));
            environment.put("SERVER_PORT", Integer.toString(port));
            environment.put("SERVER_ADDRESS", "127.0.0.1");
            environment.put("HOST", "127.0.0.1");
            var running = new Running(process.start(), binding, log);
            children.put(port, running);
            return running;
        } catch (IOException error) {
            throw new IllegalStateException("Could not start the MCP JAR", error);
        }
    }

    private static void checkMainClassVersion(Path binary) {
        try (var jar = new JarFile(binary.toFile())) {
            var manifest = jar.getManifest();
            String mainClass = manifest == null ? null : manifest.getMainAttributes().getValue("Main-Class");
            var entry = mainClass == null ? null : jar.getJarEntry(mainClass.replace('.', '/') + ".class");
            if (entry == null) return;
            try (var input = new DataInputStream(jar.getInputStream(entry))) {
                if (input.readInt() != 0xcafebabe) return;
                input.readUnsignedShort(); // Minor class version.
                int minimumJava = input.readUnsignedShort() - 44;
                int installedJava = Runtime.version().feature();
                if (minimumJava > installedJava) {
                    throw new IllegalStateException("This MCP JAR requires Java " + minimumJava + " or newer. "
                            + "The dashboard has Java " + installedJava + ". Set ALB_MCP_JAVA to a compatible java executable and restart the dashboard.");
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not read the MCP JAR", error);
        }
    }

    public synchronized void stop(int port) {
        modernPorts.remove(port);
        var running = children.remove(port);
        if (running == null) return;
        Process process = running.process();
        var descendants = process.descendants().toList();
        descendants.forEach(ProcessHandle::destroy);
        process.destroy();
        try {
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly();
        } catch (InterruptedException interrupted) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
        descendants.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
    }

    @Override
    public synchronized void destroy() {
        List.copyOf(children.keySet()).forEach(this::stop);
    }

    public void verifyForRun(Binding binding) {
        if (binding.jar() == null) return; // Codex performs its own required MCP handshake.
        int port = validateEndpoint(binding.url()).getPort();
        if (!binding.jarSha256().equals(hash(jar(binding.jar())))) {
            throw new IllegalStateException("The MCP JAR changed after this run was queued. Launch a new run for the updated JAR.");
        }
        synchronized (this) {
            var child = children.get(port);
            if (child == null || !child.process().isAlive() || !child.binding().equals(binding)) {
                throw new IllegalStateException("Start and test the selected JAR on the Skills / MCP / Tools page before running the batch.");
            }
        }
    }

    private boolean test(Binding binding, Duration window) {
        URI uri = validateEndpoint(binding.url());
        var modern = modernRequest(uri, "tools/list", modernMessage("tools/list", json.createObjectNode(), json.readTree("1")));
        var legacy = probeRequest(uri).POST(HttpRequest.BodyPublishers.ofString("""
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26",
                  "capabilities":{},"clientInfo":{"name":"alb-check","version":"1"}}}
                """)).build();
        long stop = System.nanoTime() + window.toNanos();
        do {
            try {
                if (probe(legacy, result -> result.path("protocolVersion").isString())) return false;
                if (probe(modern, result -> result.path("tools").isArray())) return true;
                Thread.sleep(250);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("MCP connection check was interrupted.");
            }
        } while (System.nanoTime() < stop);
        throw new IllegalStateException("No Streamable HTTP MCP response at " + uri + ". Check the port and endpoint path.");
    }

    public synchronized Binding codexBinding(Binding binding) {
        if (binding == null || binding.jar() == null) return binding;
        int port = URI.create(binding.url()).getPort();
        if (!modernPorts.contains(port)) return binding;
        String url = "http://127.0.0.1:" + dashboardPort + "/api/tooling/mcp/compat/" + port;
        return new Binding(binding.name(), url, binding.jar(), binding.jarSha256(), binding.tools(), binding.launchFingerprint());
    }

    public ResponseEntity<JsonNode> legacyTools(int port, JsonNode request) {
        URI target;
        synchronized (this) {
            var child = children.get(port);
            if (!modernPorts.contains(port) || child == null || !child.process().isAlive()) {
                return ResponseEntity.notFound().build();
            }
            target = URI.create(child.binding().url());
        }
        String method = request.path("method").asString("");
        JsonNode id = request.get("id");
        if (id == null) return ResponseEntity.accepted().build();
        var reply = json.createObjectNode().put("jsonrpc", "2.0");
        reply.set("id", id);
        switch (method) {
            case "initialize" -> {
                var result = reply.putObject("result");
                result.put("protocolVersion", "2025-06-18");
                result.putObject("serverInfo").put("name", "benchmark-mcp-tools").put("version", "1");
                result.putObject("capabilities").putObject("tools");
            }
            case "ping" -> reply.putObject("result");
            case "tools/list", "tools/call" -> {
                try {
                    var response = http.send(modernRequest(target, method, modernMessage(method, request.get("params"), id)),
                            HttpResponse.BodyHandlers.ofString());
                    var upstream = json.readTree(response.body());
                    if (upstream != null && (upstream.path("result").isObject() || upstream.path("error").isObject())) {
                        return ResponseEntity.ok(upstream);
                    }
                    reply.putObject("error").put("code", -32603).put("message", "MCP server returned an invalid response.");
                } catch (IOException | RuntimeException error) {
                    reply.putObject("error").put("code", -32603).put("message", "MCP server request failed.");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    reply.putObject("error").put("code", -32603).put("message", "MCP server request interrupted.");
                }
            }
            default -> reply.putObject("error").put("code", -32601).put("message", "This MCP endpoint supports tools.");
        }
        return ResponseEntity.ok(reply);
    }

    private JsonNode modernMessage(String method, JsonNode incoming, JsonNode id) {
        var message = json.createObjectNode().put("jsonrpc", "2.0").put("method", method);
        message.set("id", id);
        var params = message.putObject("params");
        if (incoming != null && incoming.isObject()) {
            for (var entry : incoming.properties()) {
                if (!"_meta".equals(entry.getKey())) params.set(entry.getKey(), entry.getValue());
            }
        }
        var metadata = params.putObject("_meta");
        metadata.put("io.modelcontextprotocol/protocolVersion", MODERN_PROTOCOL);
        metadata.putObject("io.modelcontextprotocol/clientInfo").put("name", "agent-language-benchmark").put("version", "1");
        metadata.putObject("io.modelcontextprotocol/clientCapabilities");
        return message;
    }

    private HttpRequest modernRequest(URI target, String method, JsonNode message) {
        var request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .header("MCP-Protocol-Version", MODERN_PROTOCOL).header("Mcp-Method", method);
        if ("tools/call".equals(method)) {
            String name = message.path("params").path("name").asString("");
            if (name.matches("[A-Za-z0-9_.-]+")) request.header("Mcp-Name", name);
        }
        return request.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(message))).build();
    }

    private static HttpRequest.Builder probeRequest(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(2))
                .header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream");
    }

    private boolean probe(HttpRequest request, java.util.function.Predicate<tools.jackson.databind.JsonNode> check)
            throws InterruptedException {
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body(); var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                if (response.statusCode() < 200 || response.statusCode() >= 300) return false;
                var task = executor.submit(() -> {
                    boolean events = response.headers().firstValue("Content-Type").orElse("").contains("text/event-stream");
                    if (!events) return matches(json.readTree(body), check);
                    try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(body, java.nio.charset.StandardCharsets.UTF_8))) {
                        var data = new StringBuilder();
                        for (String line; (line = reader.readLine()) != null;) {
                            if (line.startsWith("data:")) {
                                data.append(line.substring(5).stripLeading()).append('\n');
                            } else if (line.isEmpty() && !data.isEmpty()) {
                                var node = json.readTree(data.toString());
                                if (matches(node, check)) return true;
                                if (node != null && node.path("error").isObject()) return false;
                                data.setLength(0);
                            }
                        }
                        return !data.isEmpty() && matches(json.readTree(data.toString()), check);
                    }
                });
                try {
                    return task.get(2, TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException timeout) {
                    body.close();
                    task.cancel(true);
                    return false;
                } catch (java.util.concurrent.ExecutionException malformedResponse) {
                    return false;
                }
            }
        } catch (IOException retry) {
            return false;
        }
    }

    private static boolean matches(tools.jackson.databind.JsonNode node,
                                   java.util.function.Predicate<tools.jackson.databind.JsonNode> check) {
        return node != null && check.test(node.path("result"));
    }

    static URI localEndpoint(Integer port, String path) {
        if (port == null || port < 1024 || port > 65535) throw new IllegalArgumentException("Enter a port between 1024 and 65535.");
        String route = path == null || path.isBlank() ? "/mcp" : path;
        if (!route.matches("/[a-zA-Z0-9/_~-]*")) throw new IllegalArgumentException("Enter a loopback endpoint path such as /mcp.");
        return URI.create("http://127.0.0.1:" + port + route);
    }

    static URI validateEndpoint(String url) {
        URI uri;
        try {
            uri = URI.create(Objects.toString(url, "").strip());
        } catch (IllegalArgumentException badUrl) {
            throw new IllegalArgumentException("Enter an HTTPS MCP URL or a loopback HTTP URL.");
        }
        boolean https = "https".equals(uri.getScheme()) && uri.getHost() != null;
        boolean loopback = "http".equals(uri.getScheme())
                && Set.of("127.0.0.1", "localhost", "[::1]").contains(Objects.toString(uri.getHost(), ""));
        if ((!https && !loopback)
                || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null
                || !uri.toString().equals(SecretRedactor.redact(uri.toString()))) {
            throw new IllegalArgumentException("Use an HTTPS or loopback HTTP MCP URL without credentials or query parameters.");
        }
        return uri;
    }

    static void validateJarName(String name) {
        if (name == null || !name.matches("[a-zA-Z0-9][a-zA-Z0-9._-]*\\.jar")) {
            throw new IllegalArgumentException("Choose a JAR filename from the MCP folder.");
        }
    }

    private Path jar(String name) {
        validateJarName(name);
        return directories.stream().map(directory -> directory.resolve(name)).filter(McpServers::regularJar).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("The configured JAR is missing from the MCP folders."));
    }

    private static boolean regularJar(Path path) {
        return path.getFileName().toString().matches("[a-zA-Z0-9][a-zA-Z0-9._-]*\\.jar")
                && Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS);
    }

    private static void assertFree(int port) {
        try (var socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress("127.0.0.1", port));
        } catch (IOException used) {
            throw new IllegalStateException("Port " + port + " is already in use. Choose a free MCP port.");
        }
    }

    private static String hashText(String value) {
        return HexFormat.of().formatHex(digest().digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String hash(Path path) {
        try (var input = Files.newInputStream(path)) {
            var digest = digest();
            new java.security.DigestInputStream(input, digest).transferTo(java.io.OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException error) {
            throw new IllegalStateException("Could not fingerprint the MCP JAR", error);
        }
    }
}
