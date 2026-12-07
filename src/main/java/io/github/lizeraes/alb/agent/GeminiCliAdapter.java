package io.github.lizeraes.alb.agent;

import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.AgentReadiness;
import io.github.lizeraes.alb.execution.CancellationToken;
import io.github.lizeraes.alb.execution.CommandRunner;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Gemini CLI. Official headless interface is {@code gemini -p --output-format stream-json}.
 * See https://google-gemini.github.io/gemini-cli/docs/cli/headless.html
 */
@Component
public class GeminiCliAdapter extends AbstractCliAdapter {

    private static final String SETUP = """
            Install: npm install -g @google/gemini-cli

            Authenticate (required). Copy `.env.example` to `.env` in this repo root and set
            GEMINI_API_KEY from https://aistudio.google.com/apikey, save, then click Live test —
            no dashboard restart. Sourcing the key in another terminal does not reach this process.
            GOOGLE_API_KEY is an alias. Alternatively run `gemini` once and complete Google sign-in.

            Gemini CLI 0.72+ also accepts ~/.gemini/settings.json with
            security.auth.selectedType = "gemini-api-key". Without a key or login the CLI exits 41:
            "Please set an Auth method ... GEMINI_API_KEY".
            """;

    @Override
    protected String setupInstructions() {
        return SETUP;
    }

    public GeminiCliAdapter(CommandRunner commandRunner, JsonMapper jsonMapper) {
        super(commandRunner, jsonMapper);
    }

    @Override
    public AgentId id() {
        return AgentId.GEMINI;
    }

    @Override
    public List<String> suggestedModels() {
        return List.of("auto", "gemini-2.5-pro", "gemini-3.5-flash", "gemini-3.1-flash-lite");
    }

    @Override
    public List<AgentParameterSpec> parameters() {
        return List.of(
                AgentParameterSpec.select("model", "Model", "Passed as -m. Refresh to query `gemini --list-models`.", suggestedModels()),
                AgentParameterSpec.select("approvalMode", "Approval mode", "--approval-mode for unattended runs.",
                        List.of("yolo", "auto_edit", "plan", "default")),
                AgentParameterSpec.text("extraArgs", "Extra CLI args", "Whitespace-separated flags appended after the standard headless flags.")
        );
    }

    @Override
    public Map<String, String> defaultSettings() {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("model", "");
        defaults.put("approvalMode", "yolo");
        defaults.put("extraArgs", "");
        return defaults;
    }

    @Override
    public AgentModelDiscovery discoverModels() {
        Optional<Path> executable = findCli();
        if (executable.isEmpty()) {
            return new AgentModelDiscovery(suggestedModels(), "", "Gemini CLI is not installed. Showing last known ids.", "");
        }
        Map<String, String> env = authEnv();
        String output = ExecutableProbe.runText(executable.get(), List.of("--list-models"), 30, env);
        List<String> live = parseModelLines(output);
        List<String> models = mergeModels(suggestedModels(), live);
        return new AgentModelDiscovery(
                models,
                executable.get() + " --list-models",
                live.isEmpty() && (output.isBlank() || output.toLowerCase().contains("error"))
                        ? "Could not parse a live list; showing documented Gemini model ids."
                        : "Live list from `gemini --list-models`, plus documented ids.",
                output.length() > 4000 ? output.substring(0, 4000) + "…" : output
        );
    }

    @Override
    public String updateCommandHint() {
        return "npm update -g @google/gemini-cli";
    }

    @Override
    public AgentUpdateResult checkForUpdates() {
        Optional<Path> executable = findCli();
        String version = executable.map(path -> ExecutableProbe.runText(path, List.of("--version"), 8)).orElse("");
        return new AgentUpdateResult(
                false,
                updateCommandHint(),
                "Gemini CLI has no update subcommand. Update the npm package to pick up new models. Current version: "
                        + (version.isBlank() ? "unknown" : version) + ".",
                version
        );
    }

    @Override
    public List<String> bundledTools() {
        return List.of("read_file", "write_file", "run_shell_command", "web_search");
    }

    @Override
    protected String[] binaries() {
        return new String[] {"gemini"};
    }

    @Override
    protected List<String> smokeArgs() {
        return List.of("-p", "Reply with the single word pong and nothing else.");
    }

    @Override
    protected Map<String, String> smokeEnv() {
        return authEnv();
    }

    @Override
    protected AgentGuide guide() {
        return new AgentGuide(
                List.of("npm install -g @google/gemini-cli"),
                List.of(
                        new AgentGuide.EnvVarHint("GEMINI_API_KEY", "Required unless you already signed in with `gemini`. Create a key at https://aistudio.google.com/apikey."),
                        new AgentGuide.EnvVarHint("GOOGLE_API_KEY", "Alias if GEMINI_API_KEY is empty.")
                ),
                "gemini",
                "GEMINI_API_KEY=",
                "Put the key in `.env` at the repo root (copy from `.env.example`). Save, then click Live test — no dashboard restart. `export` in another terminal does not reach this app. `gemini` Google login also works."
        );
    }

    @Override
    protected String authMechanism() {
        return "Existing Gemini CLI Google login, GEMINI_API_KEY, or GOOGLE_API_KEY";
    }

    @Override
    public AgentStatus probe() {
        Optional<Path> executable = ExecutableProbe.findOnPath("gemini");
        if (executable.isEmpty()) {
            return notInstalled("Gemini CLI (`gemini`)", SETUP);
        }
        String version = ExecutableProbe.runText(executable.get(), List.of("--version"), 8);
        if (version.toLowerCase().contains("enoent") || version.toLowerCase().contains("error: spawn")) {
            return status(executable.get(), version, AgentReadiness.UNSUPPORTED,
                    "Gemini CLI is installed but failed to start.", SETUP);
        }
        boolean apiKey = envSet("GEMINI_API_KEY", "GOOGLE_API_KEY");
        return status(executable.get(), version, AgentReadiness.INSTALLED,
                apiKey
                        ? "CLI is installed and GEMINI_API_KEY or GOOGLE_API_KEY is in `.env`. Click Live test — no restart needed."
                        : "CLI is installed. Save GEMINI_API_KEY in `.env` or run `gemini` to sign in, then Live test. No dashboard restart.",
                SETUP);
    }

    @Override
    public AgentExecutionResult execute(AgentExecutionRequest request, CancellationToken cancellation)
            throws IOException, InterruptedException {
        Path executable = ExecutableProbe.findOnPath("gemini")
                .orElseThrow(() -> new IOException("Gemini CLI is not installed"));
        List<String> args = new ArrayList<>();
        args.add("-p");
        args.add(request.prompt());
        args.add("--output-format");
        args.add("stream-json");
        args.add("--approval-mode");
        args.add(request.setting("approvalMode", "yolo"));
        args.add("--skip-trust");
        addModelFlag(args, "-m", request);
        addExtraArgs(args, request);
        return runCli(request, cancellation, executable, args, authEnv());
    }

    private Map<String, String> authEnv() {
        Map<String, String> env = new LinkedHashMap<>();
        String gemini = firstNonBlankEnv("GEMINI_API_KEY");
        String google = firstNonBlankEnv("GOOGLE_API_KEY");
        if (gemini != null) {
            env.put("GEMINI_API_KEY", gemini);
            ensureApiKeyAuthType();
        } else if (google != null) {
            env.put("GOOGLE_API_KEY", google);
            env.put("GEMINI_API_KEY", google);
            ensureApiKeyAuthType();
        }
        return env;
    }

    /**
     * Gemini CLI 0.72 headless mode reads {@code security.auth.selectedType} from
     * {@code ~/.gemini/settings.json}. When we have an API key, set that type if the
     * user has not already chosen another method, so the CLI does not ignore the key.
     */
    private void ensureApiKeyAuthType() {
        Path settings = Path.of(System.getProperty("user.home"), ".gemini", "settings.json");
        try {
            Files.createDirectories(settings.getParent());
            if (Files.isRegularFile(settings)) {
                String raw = Files.readString(settings);
                if (raw.contains("selectedType")) {
                    return;
                }
            }
            if (!Files.exists(settings)) {
                Files.writeString(settings, """
                        {
                          "security": {
                            "auth": {
                              "selectedType": "gemini-api-key"
                            }
                          }
                        }
                        """);
            }
        } catch (Exception ignored) {
            // Best-effort. Missing settings still work when GEMINI_API_KEY is in the process env.
        }
    }

    @Override
    protected void consumeEvent(JsonNode node, EventAccumulator accumulator, java.util.List<io.github.lizeraes.alb.domain.MetricValue> metrics) {
        String type = node.path("type").asString("");
        if ("tool_use".equals(type)) {
            accumulator.toolCalls++;
        }
        if ("message".equals(type) && "assistant".equals(node.path("role").asString(""))) {
            accumulator.turns++;
        }
        accumulator.apply(TokenUsage.parse(node));
    }
}
