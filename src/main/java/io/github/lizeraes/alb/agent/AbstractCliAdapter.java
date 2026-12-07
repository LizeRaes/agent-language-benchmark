package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.config.DotenvLoader;
import io.github.lizeraes.alb.domain.AgentReadiness;
import io.github.lizeraes.alb.domain.MetricSource;
import io.github.lizeraes.alb.domain.MetricValue;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.CommandRequest;
import io.github.lizeraes.alb.execution.CommandResult;
import io.github.lizeraes.alb.execution.CommandRunner;
import io.github.lizeraes.alb.security.SecretRedactor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public abstract class AbstractCliAdapter implements AgentAdapter {

    protected final CommandRunner commandRunner;
    protected final JsonMapper jsonMapper;

    protected AbstractCliAdapter(CommandRunner commandRunner, JsonMapper jsonMapper) {
        this.commandRunner = commandRunner;
        this.jsonMapper = jsonMapper;
    }

    protected AgentStatus notInstalled(String executableHint, String instructions) {
        return new AgentStatus(
                id(),
                id().displayName(),
                AgentReadiness.NOT_INSTALLED,
                null,
                null,
                authMechanism(),
                executableHint + " was not found on PATH.",
                instructions,
                suggestedModels(),
                bundledTools(),
                guide()
        );
    }

    protected AgentStatus status(Path executable, String version, AgentReadiness readiness, String message, String instructions) {
        String safeVersion = version == null ? null : version.lines().findFirst().orElse(version);
        if (safeVersion != null && safeVersion.length() > 160) {
            safeVersion = safeVersion.substring(0, 157) + "...";
        }
        if (safeVersion != null && safeVersion.toLowerCase().startsWith("error:")) {
            safeVersion = "failed to start";
        }
        return new AgentStatus(
                id(),
                id().displayName(),
                readiness,
                executable.toString(),
                safeVersion,
                authMechanism(),
                message,
                instructions,
                suggestedModels(),
                bundledTools(),
                guide()
        );
    }

    protected abstract AgentGuide guide();

    protected abstract String[] binaries();

    protected abstract List<String> smokeArgs();

    protected Map<String, String> smokeEnv() {
        return Map.of();
    }

    protected Optional<Path> findCli() {
        return ExecutableProbe.findOnPath(binaries());
    }

    @Override
    public AgentStatus quickProbe() {
        Optional<Path> executable = findCli();
        if (executable.isEmpty()) {
            return notInstalled(id().displayName() + " CLI (`" + binaries()[0] + "`)", "");
        }
        return status(executable.get(), null, AgentReadiness.INSTALLED, unprovenAuthMessage(), setupInstructions());
    }

    protected String setupInstructions() {
        return "";
    }

    protected String unprovenAuthMessage() {
        return "CLI found on PATH. Click Live test to validate, or launch a run.";
    }

    @Override
    public Optional<Path> executable() {
        return findCli();
    }

    protected AgentUpdateResult runUpdate(List<String> args, String missingMessage) {
        Optional<Path> executable = findCli();
        if (executable.isEmpty()) {
            return new AgentUpdateResult(false, "", missingMessage, "");
        }
        List<String> command = new ArrayList<>();
        command.add(executable.get().toString());
        command.addAll(args);
        String output = ExecutableProbe.runText(executable.get(), args, 90);
        boolean ok = output != null && !output.toLowerCase().contains("error") && !output.toLowerCase().startsWith("unknown");
        return new AgentUpdateResult(ok, String.join(" ", command), ok ? "Update check finished." : "The CLI reported a problem while checking for updates.", output == null ? "" : output);
    }

    protected List<String> parseModelLines(String output) {
        if (output == null || output.isBlank()) {
            return List.of();
        }
        List<String> models = new ArrayList<>();
        for (String line : output.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isBlank() || trimmed.startsWith("Available") || trimmed.startsWith("Description")
                    || trimmed.startsWith("Context") || trimmed.startsWith("Error") || trimmed.startsWith("Usage")) {
                continue;
            }
            java.util.regex.Matcher labeled = java.util.regex.Pattern.compile("^([A-Za-z][A-Za-z0-9._:-]*)\\s+\\(").matcher(trimmed);
            if (labeled.find()) {
                addUnique(models, labeled.group(1));
                continue;
            }
            String token = trimmed.split("\\s+")[0].replace(":", "").replace(",", "");
            if (token.length() >= 3 && token.matches("[A-Za-z][A-Za-z0-9._:-]*") && !models.contains(token)) {
                models.add(token);
            }
        }
        return models;
    }

    protected String resolvedModel(AgentExecutionRequest request) {
        if (request.model() != null && !request.model().isBlank()) {
            return request.model();
        }
        return request.setting("model", "");
    }

    protected void addModelFlag(List<String> args, String flag, AgentExecutionRequest request) {
        String model = resolvedModel(request);
        if (!model.isBlank()) {
            args.add(flag);
            args.add(model);
        }
    }

    protected void addExtraArgs(List<String> args, AgentExecutionRequest request) {
        String extra = request.setting("extraArgs", "");
        if (extra.isBlank()) {
            return;
        }
        for (String part : extra.trim().split("\\s+")) {
            if (!part.isBlank()) {
                args.add(part);
            }
        }
    }

    protected List<String> mergeModels(List<String> preferred, List<String> extra) {
        List<String> models = new ArrayList<>();
        if (preferred != null) {
            for (String token : preferred) {
                addUnique(models, token);
            }
        }
        if (extra != null) {
            for (String token : extra) {
                addUnique(models, token);
            }
        }
        return models;
    }

    private static void addUnique(List<String> models, String token) {
        if (token != null && !token.isBlank() && !models.contains(token)) {
            models.add(token);
        }
    }

    @Override
    public AgentTestResult smokeTest(Path dataDir) {
        Optional<Path> executable = findCli();
        if (executable.isEmpty()) {
            return new AgentTestResult(
                    id().id(),
                    false,
                    "not_installed",
                    id().displayName() + " is not on PATH. Install it first, then retry.",
                    "",
                    null,
                    0
            );
        }
        try {
            Path dir = dataDir.resolve("agent-tests").resolve(id().id());
            Files.createDirectories(dir);
            Path stdout = dir.resolve("stdout.txt");
            Path stderr = dir.resolve("stderr.txt");
            List<String> command = new ArrayList<>();
            command.add(executable.get().toString());
            command.addAll(smokeArgs());
            Instant started = Instant.now();
            CommandResult result = commandRunner.run(new CommandRequest(
                    command,
                    dir,
                    smokeEnv(),
                    Duration.ofSeconds(45),
                    stdout,
                    stderr,
                    null,
                    true,
                    false,
                    null
            ), new CancellationToken());
            String output = SecretRedactor.redact((read(stdout) + "\n" + read(stderr)).trim());
            if (output.length() > 2000) {
                output = output.substring(0, 2000) + "…";
            }
            long ms = result.duration() == null
                    ? Duration.between(started, Instant.now()).toMillis()
                    : result.duration().toMillis();
            if (result.timedOut()) {
                return new AgentTestResult(id().id(), false, "timed_out",
                        "The CLI did not respond within 45 seconds. Check login, credits, and network.",
                        output, result.exitCode(), ms);
            }
            String lower = output.toLowerCase();
            if (looksLikeAuthFailure(lower)) {
                return new AgentTestResult(id().id(), false, "auth_required",
                        "The CLI ran but authentication or billing failed. Sign in or set the API key, then retry.",
                        output, result.exitCode(), ms);
            }
            boolean pong = lower.contains("pong");
            boolean ok = result.succeeded() || pong;
            return new AgentTestResult(
                    id().id(),
                    ok,
                    ok ? "passed" : "failed",
                    ok
                            ? "Live call succeeded. " + id().displayName() + " can run from this machine."
                            : "The CLI started but the test prompt did not complete cleanly. See the output.",
                    output,
                    result.exitCode(),
                    ms
            );
        } catch (Exception e) {
            return new AgentTestResult(
                    id().id(),
                    false,
                    "failed",
                    e.getMessage() == null ? e.toString() : e.getMessage(),
                    "",
                    null,
                    0
            );
        }
    }

    private boolean looksLikeAuthFailure(String lower) {
        return lower.contains("not logged in")
                || lower.contains("unauthorized")
                || lower.contains("authentication")
                || lower.contains("auth method")
                || lower.contains("api key")
                || lower.contains("gemini_api_key")
                || lower.contains("credit balance")
                || lower.contains("too low")
                || lower.contains("please run") && lower.contains("login");
    }

    private String read(Path path) {
        try {
            if (!Files.isRegularFile(path)) {
                return "";
            }
            return Files.readString(path);
        } catch (IOException e) {
            return "";
        }
    }

    protected String firstNonBlankEnv(String... keys) {
        for (String key : keys) {
            String value = DotenvLoader.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    protected boolean envSet(String... keys) {
        return firstNonBlankEnv(keys) != null;
    }

    protected AgentExecutionResult runCli(
            AgentExecutionRequest request,
            CancellationToken cancellation,
            Path executable,
            List<String> args,
            Map<String, String> extraEnv
    ) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(executable.toString());
        command.addAll(args);
        Files.writeString(request.eventsFile(), "", StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        List<MetricValue> metrics = new ArrayList<>();
        EventAccumulator accumulator = new EventAccumulator();
        CommandResult result = commandRunner.run(new CommandRequest(
                command,
                request.workspace(),
                extraEnv,
                request.timeout(),
                request.stdoutFile(),
                request.stderrFile(),
                line -> {
                    parseLine(line, accumulator, metrics);
                    try {
                        Files.writeString(
                                request.eventsFile(),
                                SecretRedactor.redact(line) + System.lineSeparator(),
                                StandardOpenOption.CREATE,
                                StandardOpenOption.APPEND
                        );
                    } catch (IOException ignored) {
                        // event persistence is best-effort during streaming
                    }
                    if (request.eventSink() != null) {
                        request.eventSink().accept(line);
                    }
                },
                true,
                false,
                null
        ), cancellation);
        metrics.add(MetricValue.of("agent.wall_clock_ms", result.duration().toMillis(), "ms", MetricSource.MEASURED));
        metrics.add(MetricValue.of("agent.exit_code", result.exitCode(), "count", MetricSource.MEASURED));
        if (accumulator.inputTokens > 0 || accumulator.outputTokens > 0 || accumulator.totalTokens > 0) {
            addTokenMetrics(metrics, accumulator);
        } else {
            metrics.add(MetricValue.unavailable("tokens.total", "This CLI did not emit token usage for the run."));
        }
        if (accumulator.costUsd != null) {
            metrics.add(new MetricValue("cost.provider_reported_usd", accumulator.costUsd, "USD",
                    MetricSource.PROVIDER_REPORTED, accumulator.costExplanation));
        }
        return new AgentExecutionResult(
                result,
                redactCommand(command),
                metrics,
                accumulator.modelRequests,
                accumulator.turns,
                accumulator.toolCalls,
                accumulator.notes,
                accumulator.modelSnapshot
        );
    }

    protected void parseLine(String line, EventAccumulator accumulator, List<MetricValue> metrics) {
        String trimmed = line.trim();
        if (!trimmed.startsWith("{")) {
            return;
        }
        try {
            JsonNode node = jsonMapper.readTree(trimmed);
            consumeEvent(node, accumulator, metrics);
            ModelSnapshot.capture(node, accumulator);
        } catch (Exception ignored) {
            // non-JSON progress lines are stored as raw stdout
        }
    }

    protected abstract void consumeEvent(JsonNode node, EventAccumulator accumulator, List<MetricValue> metrics);

    protected abstract String authMechanism();

    protected Map<String, String> envWith(String key, String value) {
        Map<String, String> env = new LinkedHashMap<>();
        if (value != null && !value.isBlank()) {
            env.put(key, value);
        }
        return env;
    }

    private void addTokenMetrics(List<MetricValue> metrics, EventAccumulator accumulator) {
        if (accumulator.accounting != null && accumulator.accounting.present()) {
            metrics.addAll(accumulator.accounting.toMetrics());
            return;
        }
        if (accumulator.inputTokens <= 0 && accumulator.outputTokens <= 0 && accumulator.totalTokens <= 0) {
            return;
        }
        if (accumulator.inputTokens > 0) {
            metrics.add(MetricValue.of("tokens.input", accumulator.inputTokens, "tokens", MetricSource.PROVIDER_REPORTED));
        }
        if (accumulator.outputTokens > 0) {
            metrics.add(MetricValue.of("tokens.output", accumulator.outputTokens, "tokens", MetricSource.PROVIDER_REPORTED));
        }
        long total = accumulator.totalTokens > 0
                ? accumulator.totalTokens
                : accumulator.inputTokens + accumulator.outputTokens;
        if (total > 0) {
            metrics.add(MetricValue.of("tokens.total", total, "tokens", MetricSource.DERIVED));
        }
        metrics.add(MetricValue.unavailable("tokens.cache_read",
                "This CLI event stream did not report cache-read tokens."));
    }

    private List<String> redactCommand(List<String> command) {
        List<String> redacted = new ArrayList<>();
        boolean hideNext = false;
        for (String part : command) {
            if (hideNext) {
                redacted.add("***");
                hideNext = false;
                continue;
            }
            if (part.equals("--api-key") || part.equals("--anthropic-api-key")) {
                redacted.add(part);
                hideNext = true;
                continue;
            }
            redacted.add(SecretRedactor.redact(part));
        }
        return redacted;
    }

    protected static final class EventAccumulator {
        long inputTokens;
        long outputTokens;
        long cachedTokens;
        long reasoningTokens;
        long totalTokens;
        TokenUsage accounting;
        boolean gotCumulativeUsage;
        Double costUsd;
        String costExplanation;
        int modelRequests;
        int turns;
        int toolCalls;
        int fileReads;
        int fileWrites;
        int shellCommands;
        String notes;
        String modelSnapshot;

        void apply(TokenUsage usage) {
            if (usage == null || !usage.present()) {
                return;
            }
            if (usage.cumulative) {
                accounting = usage;
                inputTokens = usage.input;
                outputTokens = usage.output;
                cachedTokens = usage.cached;
                reasoningTokens = TokenUsage.nz(usage.reasoning);
                totalTokens = usage.total;
                gotCumulativeUsage = true;
                return;
            }
            if (gotCumulativeUsage) {
                return;
            }
            accounting = usage;
            inputTokens = Math.max(inputTokens, usage.input);
            outputTokens += usage.output;
            cachedTokens = Math.max(cachedTokens, usage.cached);
            reasoningTokens = Math.max(reasoningTokens, TokenUsage.nz(usage.reasoning));
            totalTokens = Math.max(totalTokens, usage.total);
        }
    }

    protected Optional<Double> asDouble(JsonNode node, String... names) {
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && value.isNumber()) {
                return Optional.of(value.asDouble());
            }
        }
        return Optional.empty();
    }

    protected long asLong(JsonNode node, String... names) {
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && value.isNumber()) {
                return value.asLong();
            }
        }
        return 0;
    }
}
