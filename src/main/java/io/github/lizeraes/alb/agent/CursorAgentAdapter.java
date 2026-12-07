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
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Cursor Agent CLI. Official non-interactive interface is print mode:
 * {@code agent -p --output-format stream-json}. See
 * https://cursor.com/docs/cli/headless and https://cursor.com/docs/cli/using
 */
@Component
public class CursorAgentAdapter extends AbstractCliAdapter {

    private static final String SETUP = """
            Install: curl https://cursor.com/install -fsS | bash
            Then add ~/.local/bin to PATH if `agent` is not found.

            Authenticate — pick one. No dashboard restart.

            1) API key (typical for this bench)
               • Create a user API key: Cursor Dashboard → API Keys
                 https://cursor.com/dashboard
               • Copy `.env.example` to `.env` in this repo root (not `.env.example`).
               • Set CURSOR_API_KEY=<paste the key> and save the file.
               • Click Live test here. The dashboard re-reads `.env` on that click.

            2) Browser login
               • Run `agent login` in a terminal, then click Live test.

            Cursor IDE being signed in is not the `agent` CLI. `export CURSOR_API_KEY=...`
            in another terminal does not reach this dashboard. Docs:
            https://cursor.com/docs/cli/headless
            """;

    @Override
    protected String setupInstructions() {
        return SETUP;
    }

    public CursorAgentAdapter(CommandRunner commandRunner, JsonMapper jsonMapper) {
        super(commandRunner, jsonMapper);
    }

    @Override
    public AgentId id() {
        return AgentId.CURSOR;
    }

    @Override
    public List<String> suggestedModels() {
        return ModelPriceBook.documentedModels("cursor");
    }

    @Override
    public List<AgentParameterSpec> parameters() {
        return List.of(
                AgentParameterSpec.select("model", "Model",
                        "Passed as --model. Refresh to query `agent --list-models`. Documented Composer ids are listed even before that.",
                        suggestedModels()),
                AgentParameterSpec.checkbox("force", "Force / YOLO", "Adds --force so the agent may run commands without prompting."),
                AgentParameterSpec.checkbox("autoReview", "Auto-review (checker)", "Adds --auto-review: a server classifier auto-runs safe tool calls."),
                AgentParameterSpec.select("sandbox", "Sandbox", "--sandbox override. Leave blank for the CLI default.",
                        List.of("", "enabled", "disabled")),
                AgentParameterSpec.text("extraArgs", "Extra CLI args", "Whitespace-separated flags appended after the standard headless flags.")
        );
    }

    @Override
    public Map<String, String> defaultSettings() {
        Map<String, String> defaults = new java.util.LinkedHashMap<>();
        defaults.put("model", "");
        defaults.put("force", "true");
        defaults.put("autoReview", "false");
        defaults.put("sandbox", "");
        defaults.put("extraArgs", "");
        return defaults;
    }

    @Override
    public AgentModelDiscovery discoverModels() {
        Optional<Path> executable = findCli();
        if (executable.isEmpty()) {
            return new AgentModelDiscovery(List.of(), "", "Cursor Agent CLI is not installed.", "");
        }
        Map<String, String> env = envWith("CURSOR_API_KEY", firstNonBlankEnv("CURSOR_API_KEY"));
        String auth = firstNonBlankEnv("CURSOR_AUTH_TOKEN");
        if (auth != null) {
            env = new java.util.LinkedHashMap<>(env);
            env.put("CURSOR_AUTH_TOKEN", auth);
        }
        String output = ExecutableProbe.runText(executable.get(), List.of("--list-models"), 30, env);
        List<String> live = parseModelLines(output);
        List<String> models = mergeModels(suggestedModels(), live);
        String note;
        if (output.toLowerCase().contains("authentication required") || output.toLowerCase().contains("not logged")) {
            note = "Listing models requires Cursor authentication (`agent login` or CURSOR_API_KEY). Showing documented Composer ids.";
        } else if (live.isEmpty()) {
            note = "No model ids were parsed from `agent --list-models`. Showing documented Composer ids; you can still type a full id.";
        } else {
            note = "Live list from `agent --list-models`, plus documented Composer ids.";
        }
        return new AgentModelDiscovery(
                models,
                executable.get() + " --list-models",
                note,
                output.length() > 4000 ? output.substring(0, 4000) + "…" : output
        );
    }

    @Override
    public String updateCommandHint() {
        return "curl https://cursor.com/install -fsS | bash";
    }

    @Override
    public AgentUpdateResult checkForUpdates() {
        Optional<Path> executable = findCli();
        String version = executable.map(path -> ExecutableProbe.runText(path, List.of("--version"), 8)).orElse("");
        return new AgentUpdateResult(
                false,
                updateCommandHint(),
                "Cursor Agent CLI has no update subcommand. Re-run the installer to get a newer build. Current version: "
                        + (version.isBlank() ? "unknown" : version) + ".",
                version
        );
    }

    @Override
    public List<String> bundledTools() {
        return List.of("read_file", "write_file", "shell", "grep", "web_fetch");
    }

    @Override
    protected String[] binaries() {
        return new String[] {"agent", "cursor-agent"};
    }

    @Override
    protected List<String> smokeArgs() {
        return List.of("-p", "Reply with the single word pong and nothing else.", "--force", "--trust", "--output-format", "text");
    }

    @Override
    protected Map<String, String> smokeEnv() {
        String key = firstNonBlankEnv("CURSOR_API_KEY");
        return key == null ? Map.of() : Map.of("CURSOR_API_KEY", key);
    }

    @Override
    protected AgentGuide guide() {
        return new AgentGuide(
                List.of(
                        "curl https://cursor.com/install -fsS | bash",
                        "export PATH=\"$HOME/.local/bin:$PATH\""
                ),
                List.of(new AgentGuide.EnvVarHint(
                        "CURSOR_API_KEY",
                        "Create at Cursor Dashboard → API Keys (https://cursor.com/dashboard). Required unless you already ran `agent login`."
                )),
                "agent login",
                "CURSOR_API_KEY=",
                "Put CURSOR_API_KEY in `.env` at this repo root and save. No dashboard restart — click Live test. "
                        + "The installer puts `agent` in ~/.local/bin. Cursor IDE login is not `agent login`."
        );
    }

    @Override
    protected String authMechanism() {
        return "CURSOR_API_KEY or existing `agent login` session";
    }

    @Override
    protected String unprovenAuthMessage() {
        if (envSet("CURSOR_API_KEY")) {
            return "CLI found on PATH. Click Live test to validate, or launch a run.";
        }
        return "CLI found on PATH. Create a key at Cursor Dashboard → API Keys (https://cursor.com/dashboard), "
                + "put CURSOR_API_KEY in this repo’s `.env`, then Live test. Or run `agent login`.";
    }

    @Override
    public AgentStatus probe() {
        Optional<Path> executable = ExecutableProbe.findOnPath("agent", "cursor-agent");
        if (executable.isEmpty()) {
            return notInstalled("Cursor Agent CLI (`agent` / `cursor-agent`)", SETUP);
        }
        String version = ExecutableProbe.runText(executable.get(), List.of("--version"), 8);
        if (version.toLowerCase().contains("enoent") || version.toLowerCase().contains("error: spawn")) {
            return status(executable.get(), version, AgentReadiness.UNSUPPORTED,
                    "The Cursor Agent CLI executable is present but failed to start.", SETUP);
        }
        boolean apiKey = envSet("CURSOR_API_KEY");
        return status(executable.get(), version, AgentReadiness.INSTALLED,
                apiKey
                        ? "CLI is installed. Click Live test to validate, or launch a run."
                        : "CLI is installed. Create a key at https://cursor.com/dashboard (API Keys), save CURSOR_API_KEY in `.env`, then Live test. Or `agent login`.",
                SETUP);
    }

    @Override
    public AgentExecutionResult execute(AgentExecutionRequest request, CancellationToken cancellation)
            throws IOException, InterruptedException {
        Path executable = ExecutableProbe.findOnPath("agent", "cursor-agent")
                .orElseThrow(() -> new IOException("Cursor Agent CLI is not installed"));
        List<String> args = new ArrayList<>();
        args.add("-p");
        args.add(request.prompt());
        if (request.flag("force", true)) {
            args.add("--force");
        }
        args.add("--trust");
        args.add("--output-format");
        args.add("stream-json");
        if (request.flag("autoReview", false)) {
            args.add("--auto-review");
        }
        String sandbox = request.setting("sandbox", "");
        if (!sandbox.isBlank()) {
            args.add("--sandbox");
            args.add(sandbox);
        }
        addModelFlag(args, "--model", request);
        addExtraArgs(args, request);
        Map<String, String> env = envWith("CURSOR_API_KEY", firstNonBlankEnv("CURSOR_API_KEY"));
        return runCli(request, cancellation, executable, args, env);
    }

    @Override
    protected void consumeEvent(JsonNode node, EventAccumulator accumulator, java.util.List<io.github.lizeraes.alb.domain.MetricValue> metrics) {
        String type = node.path("type").asString("");
        if ("tool_call".equals(type) || "tool_use".equals(type) || "tool-call".equals(type)) {
            accumulator.toolCalls++;
        }
        if ("assistant".equals(type) || "result".equals(type)) {
            accumulator.turns++;
        }
        accumulator.apply(TokenUsage.parse(node));
        asDouble(node, "total_cost_usd", "cost_usd").ifPresent(cost -> {
            accumulator.costUsd = cost;
            accumulator.costExplanation = "Value reported by Cursor Agent CLI JSON output, if present.";
        });
    }
}
