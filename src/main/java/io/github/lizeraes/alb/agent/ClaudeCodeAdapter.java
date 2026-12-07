package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.AgentReadiness;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.CommandRunner;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Claude Code CLI. Official non-interactive interface is print mode:
 * {@code claude -p --output-format stream-json}. See
 * https://code.claude.com/docs/en/headless
 */
@Component
public class ClaudeCodeAdapter extends AbstractCliAdapter {

    private static final String SETUP = """
            Install: npm install -g @anthropic-ai/claude-code

            Authenticate (required). Copy `.env.example` to `.env` in this repo and set
            ANTHROPIC_API_KEY, save, then click Live test — no dashboard restart.
            Or run `claude auth login`.
            """;

    @Override
    protected String setupInstructions() {
        return SETUP;
    }

    public ClaudeCodeAdapter(CommandRunner commandRunner, JsonMapper jsonMapper) {
        super(commandRunner, jsonMapper);
    }

    @Override
    public AgentId id() {
        return AgentId.CLAUDE_CODE;
    }

    @Override
    public List<String> suggestedModels() {
        return List.of("sonnet", "opus", "haiku", "fable");
    }

    @Override
    public List<AgentParameterSpec> parameters() {
        return List.of(
                AgentParameterSpec.select("model", "Model", "Passed as --model. Aliases track the latest snapshot of that family.", suggestedModels()),
                AgentParameterSpec.select("permissionMode", "Permission mode", "--permission-mode for unattended runs.",
                        List.of("acceptEdits", "auto", "bypassPermissions", "manual", "dontAsk", "plan")),
                AgentParameterSpec.select("effort", "Effort", "--effort. Leave blank for the CLI default.",
                        List.of("", "low", "medium", "high", "xhigh", "max")),
                AgentParameterSpec.checkbox("verbose", "Verbose", "Adds --verbose so stream-json events include more detail."),
                AgentParameterSpec.checkbox("disableSlashCommands", "Disable skills and slash commands", "Adds --disable-slash-commands."),
                AgentParameterSpec.text("allowedTools", "Allowed tools", "Comma-separated --allowedTools list."),
                AgentParameterSpec.text("agent", "Named agent", "Optional --agent override for a configured sub-agent."),
                AgentParameterSpec.textarea("appendSystemPrompt", "Append to system prompt", "Optional --append-system-prompt text."),
                AgentParameterSpec.text("extraArgs", "Extra CLI args", "Whitespace-separated flags appended after the standard headless flags.")
        );
    }

    @Override
    public Map<String, String> defaultSettings() {
        Map<String, String> defaults = new java.util.LinkedHashMap<>();
        defaults.put("model", "");
        defaults.put("permissionMode", "acceptEdits");
        defaults.put("effort", "");
        defaults.put("verbose", "true");
        defaults.put("disableSlashCommands", "false");
        defaults.put("allowedTools", "Read,Edit,Write,Bash,Glob,Grep");
        defaults.put("agent", "");
        defaults.put("appendSystemPrompt", "");
        defaults.put("extraArgs", "");
        return defaults;
    }

    @Override
    public AgentModelDiscovery discoverModels() {
        Optional<Path> executable = findCli();
        if (executable.isEmpty()) {
            return new AgentModelDiscovery(suggestedModels(), "", "Claude CLI is not installed. Showing documented aliases.", "");
        }
        String output = ExecutableProbe.runText(executable.get(), List.of("--help"), 8);
        List<String> models = new java.util.ArrayList<>(suggestedModels());
        for (String alias : List.of("sonnet", "opus", "haiku", "fable")) {
            if (output.toLowerCase().contains("'" + alias + "'") || output.toLowerCase().contains("\"" + alias + "\"")) {
                if (!models.contains(alias)) {
                    models.add(alias);
                }
            }
        }
        return new AgentModelDiscovery(
                models,
                executable.get() + " --help",
                "Claude Code has no --list-models command. These are the aliases from `claude --help` (sonnet/opus/haiku/fable). Full snapshot names can be typed.",
                output.length() > 4000 ? output.substring(0, 4000) + "…" : output
        );
    }

    @Override
    public boolean updateSupported() {
        return true;
    }

    @Override
    public String updateCommandHint() {
        return "claude update";
    }

    @Override
    public AgentUpdateResult checkForUpdates() {
        return runUpdate(List.of("update"), "Claude Code CLI is not installed.");
    }

    @Override
    public List<String> bundledTools() {
        return List.of("Read", "Edit", "Write", "Bash", "Glob", "Grep");
    }

    @Override
    protected String[] binaries() {
        return new String[] {"claude"};
    }

    @Override
    protected List<String> smokeArgs() {
        return List.of("-p", "Reply with the single word pong and nothing else.", "--output-format", "text");
    }

    @Override
    protected Map<String, String> smokeEnv() {
        String key = firstNonBlankEnv("ANTHROPIC_API_KEY");
        return key == null ? Map.of() : Map.of("ANTHROPIC_API_KEY", key);
    }

    @Override
    protected AgentGuide guide() {
        return new AgentGuide(
                List.of("npm install -g @anthropic-ai/claude-code"),
                List.of(new AgentGuide.EnvVarHint("ANTHROPIC_API_KEY", "Required unless you already ran `claude auth login`.")),
                "claude auth login",
                "ANTHROPIC_API_KEY=",
                "Put the key in `.env` at the repo root (copy from `.env.example`). Save, then click Live test — no dashboard restart."
        );
    }

    @Override
    protected String authMechanism() {
        return "Existing `claude auth login` session or ANTHROPIC_API_KEY";
    }

    @Override
    public AgentStatus probe() {
        Optional<Path> executable = ExecutableProbe.findOnPath("claude");
        if (executable.isEmpty()) {
            return notInstalled("Claude Code CLI (`claude`)", SETUP);
        }
        String version = ExecutableProbe.runText(executable.get(), List.of("--version"), 8);
        if (version.toLowerCase().contains("enoent") || version.toLowerCase().contains("error: spawn")) {
            return status(executable.get(), version, AgentReadiness.UNSUPPORTED,
                    "Claude Code CLI is installed but failed to start.", SETUP);
        }
        boolean apiKey = envSet("ANTHROPIC_API_KEY");
        return status(executable.get(), version, AgentReadiness.INSTALLED,
                apiKey
                        ? "CLI is installed and ANTHROPIC_API_KEY is in `.env`. Click Live test — no restart needed."
                        : "CLI is installed. Save ANTHROPIC_API_KEY in `.env` or run `claude auth login`, then Live test. No dashboard restart.",
                SETUP);
    }

    @Override
    public AgentExecutionResult execute(AgentExecutionRequest request, CancellationToken cancellation)
            throws IOException, InterruptedException {
        Path executable = ExecutableProbe.findOnPath("claude")
                .orElseThrow(() -> new IOException("Claude Code CLI is not installed"));
        List<String> args = new ArrayList<>();
        args.add("-p");
        args.add(request.prompt());
        args.add("--output-format");
        args.add("stream-json");
        if (request.flag("verbose", true)) {
            args.add("--verbose");
        }
        args.add("--permission-mode");
        args.add(request.setting("permissionMode", "acceptEdits"));
        String tools = request.setting("allowedTools", "Read,Edit,Write,Bash,Glob,Grep");
        if (!tools.isBlank()) {
            args.add("--allowedTools");
            args.add(tools);
        }
        String effort = request.setting("effort", "");
        if (!effort.isBlank()) {
            args.add("--effort");
            args.add(effort);
        }
        String namedAgent = request.setting("agent", "");
        if (!namedAgent.isBlank()) {
            args.add("--agent");
            args.add(namedAgent);
        }
        if (request.flag("disableSlashCommands", false)) {
            args.add("--disable-slash-commands");
        }
        String append = request.setting("appendSystemPrompt", "");
        if (!append.isBlank()) {
            args.add("--append-system-prompt");
            args.add(append);
        }
        addModelFlag(args, "--model", request);
        addExtraArgs(args, request);
        Map<String, String> env = envWith("ANTHROPIC_API_KEY", firstNonBlankEnv("ANTHROPIC_API_KEY"));
        return runCli(request, cancellation, executable, args, env);
    }

    @Override
    protected void consumeEvent(JsonNode node, EventAccumulator accumulator, java.util.List<io.github.lizeraes.alb.domain.MetricValue> metrics) {
        String type = node.path("type").asString("");
        if ("assistant".equals(type)) {
            accumulator.turns++;
            accumulator.modelRequests++;
        }
        if ("tool_use".equals(type) || "content_block_start".equals(type) && "tool_use".equals(node.path("content_block").path("type").asString(""))) {
            accumulator.toolCalls++;
        }
        accumulator.apply(TokenUsage.parse(node));
        asDouble(node, "total_cost_usd").ifPresent(cost -> {
            accumulator.costUsd = cost;
            accumulator.costExplanation = "Claude Code reports total_cost_usd as a client-side estimate, not necessarily the invoice amount.";
        });
    }
}
