package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.analysis.ModelPriceBook;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * OpenAI Codex CLI. Official non-interactive interface is {@code codex exec}.
 * See https://learn.chatgpt.com/docs/non-interactive-mode
 */
@Component
public class CodexAgentAdapter extends AbstractCliAdapter {

    private static final String SETUP = """
            Install: npm install -g @openai/codex

            Run `codex login status` to check your sign-in. If neither OPENAI_API_KEY nor
            CODEX_API_KEY is set and you are signed out, run `codex login` and sign in
            to your approved ChatGPT workspace in the browser. Then click Live test.
            """;

    @Override
    protected String setupInstructions() {
        return SETUP;
    }

    public CodexAgentAdapter(CommandRunner commandRunner, JsonMapper jsonMapper) {
        super(commandRunner, jsonMapper);
    }

    @Override
    public AgentId id() {
        return AgentId.CODEX;
    }

    @Override
    public List<String> suggestedModels() {
        return ModelPriceBook.documentedModels("codex");
    }

    @Override
    public List<AgentParameterSpec> parameters() {
        return List.of(
                AgentParameterSpec.select("model", "Model",
                        "Passed as --model. Codex CLI has no --list-models; these are documented ids. Leave blank for the CLI default.",
                        suggestedModels()),
                AgentParameterSpec.select("sandbox", "Sandbox", "--sandbox for generated shell commands.",
                        List.of("read-only", "workspace-write", "danger-full-access")),
                AgentParameterSpec.checkbox("search", "Web search", "Adds --search so the native web_search tool is available."),
                AgentParameterSpec.text("extraArgs", "Extra CLI args", "Whitespace-separated flags appended to `codex exec`.")
        );
    }

    @Override
    public Map<String, String> defaultSettings() {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("model", "");
        defaults.put("sandbox", "workspace-write");
        defaults.put("search", "false");
        defaults.put("extraArgs", "");
        return defaults;
    }

    @Override
    public AgentModelDiscovery discoverModels() {
        return new AgentModelDiscovery(
                suggestedModels(),
                "",
                "Codex CLI has no --list-models command. Showing documented --model ids (gpt-5.1-codex is the usual CLI default). Type any other snapshot name.",
                ""
        );
    }

    @Override
    public boolean updateSupported() {
        return true;
    }

    @Override
    public String updateCommandHint() {
        return "codex update";
    }

    @Override
    public AgentUpdateResult checkForUpdates() {
        return runUpdate(List.of("update"), "Codex CLI is not installed.");
    }

    @Override
    public List<String> bundledTools() {
        return List.of("shell", "apply_patch", "web_search", "file_change");
    }

    @Override
    protected String[] binaries() {
        return new String[] {"codex"};
    }

    @Override
    protected List<String> smokeArgs() {
        return List.of("exec", "--skip-git-repo-check", "Reply with the single word pong and nothing else.");
    }

    @Override
    protected Map<String, String> smokeEnv() {
        String codex = firstNonBlankEnv("CODEX_API_KEY");
        if (codex != null) {
            return Map.of("CODEX_API_KEY", codex);
        }
        String openai = firstNonBlankEnv("OPENAI_API_KEY");
        return openai == null ? Map.of() : Map.of("OPENAI_API_KEY", openai);
    }

    @Override
    protected AgentGuide guide() {
        return new AgentGuide(
                List.of("npm install -g @openai/codex"),
                List.of(
                        new AgentGuide.EnvVarHint("OPENAI_API_KEY", "Required unless you already ran `codex login` or set CODEX_API_KEY."),
                        new AgentGuide.EnvVarHint("CODEX_API_KEY", "Optional Codex-specific key. Takes precedence over OPENAI_API_KEY.")
                ),
                "codex login",
                "OPENAI_API_KEY=\nCODEX_API_KEY=",
                "If neither key is set, reuse your ChatGPT session. Check with `codex login status` and run `codex login` if signed out. Then click Live test."
        );
    }

    @Override
    protected String authMechanism() {
        return "Existing `codex login` session, CODEX_API_KEY, or OPENAI_API_KEY";
    }

    @Override
    public AgentStatus probe() {
        Optional<Path> executable = ExecutableProbe.findOnPath("codex");
        if (executable.isEmpty()) {
            return notInstalled("Codex CLI (`codex`)", SETUP);
        }
        String version = ExecutableProbe.runText(executable.get(), List.of("--version"), 8);
        if (version.toLowerCase().contains("enoent") || version.toLowerCase().contains("error: spawn")) {
            return status(executable.get(), version, AgentReadiness.UNSUPPORTED,
                    "Codex CLI is installed but its native binary failed to start. Reinstall @openai/codex.",
                    SETUP);
        }
        boolean apiKey = envSet("CODEX_API_KEY", "OPENAI_API_KEY");
        return status(executable.get(), version, AgentReadiness.INSTALLED,
                apiKey
                        ? "CLI is installed and an OpenAI/Codex API key is in `.env`. Click Live test — no restart needed."
                        : "Check `codex login status`. If signed out, run `codex login` to sign in with ChatGPT, then click Live test.",
                SETUP);
    }

    @Override
    public AgentExecutionResult execute(AgentExecutionRequest request, CancellationToken cancellation)
            throws IOException, InterruptedException {
        Path executable = ExecutableProbe.findOnPath("codex")
                .orElseThrow(() -> new IOException("Codex CLI is not installed"));
        List<String> args = new ArrayList<>();
        args.add("exec");
        args.add("--json");
        args.add("--sandbox");
        args.add(request.setting("sandbox", "workspace-write"));
        args.add("--skip-git-repo-check");
        args.add("--trust");
        args.add("-C");
        args.add(request.workspace().toAbsolutePath().toString());
        if (request.flag("search", false)) {
            args.add("--search");
        }
        addModelFlag(args, "--model", request);
        addExtraArgs(args, request);
        for (var binding : request.mcpServers()) {
            String server = binding.codexId();
            args.add("-c");
            args.add("mcp_servers." + server + ".url=" + jsonMapper.writeValueAsString(binding.url()));
            args.add("-c");
            args.add("mcp_servers." + server + ".required=true");
        }
        args.add(request.prompt());
        Map<String, String> env = new LinkedHashMap<>();
        String codexKey = firstNonBlankEnv("CODEX_API_KEY");
        String openaiKey = firstNonBlankEnv("OPENAI_API_KEY");
        if (codexKey != null) {
            env.put("CODEX_API_KEY", codexKey);
        } else if (openaiKey != null) {
            env.put("OPENAI_API_KEY", openaiKey);
        }
        return runCli(request, cancellation, executable, args, env);
    }

    @Override
    protected void consumeEvent(JsonNode node, EventAccumulator accumulator, java.util.List<io.github.lizeraes.alb.domain.MetricValue> metrics) {
        String type = node.path("type").asString("");
        if ("turn.started".equals(type) || "turn.completed".equals(type)) {
            if ("turn.completed".equals(type)) {
                accumulator.turns++;
                accumulator.modelRequests++;
            }
        }
        if ("item.completed".equals(type) || "item.started".equals(type)) {
            JsonNode item = node.get("item");
            if (item != null) {
                String itemType = item.path("type").asString("");
                if ("command_execution".equals(itemType)) {
                    accumulator.shellCommands++;
                    accumulator.toolCalls++;
                } else if ("file_change".equals(itemType) || "mcp_tool_call".equals(itemType)) {
                    accumulator.toolCalls++;
                    if ("file_change".equals(itemType)) {
                        accumulator.fileWrites++;
                    }
                }
            }
        }
        accumulator.apply(TokenUsage.parse(node));
    }
}
