# Agentic Language Benchmark

A reproducible framework for measuring AI coding-agent effectiveness across programming languages.

## Setup

### 1. Authenticate the agents you plan to use

For Codex on a company-managed Mac, start with [ChatGPT sign-in](#codex-cli-on-a-company-managed-mac) when both Codex API key variables are unset. For agents you want to run with API keys, set the relevant variables.

```bash
export ANTHROPIC_API_KEY=...
export OPENAI_API_KEY=...
export GEMINI_API_KEY=...
export CURSOR_API_KEY=...
```

You only need the keys for the agents you will actually run. `CODEX_API_KEY` can stand in for Codex instead of `OPENAI_API_KEY`. CLI logins (`claude auth login`, `codex login`, `gemini`, `agent login`) also work.

A repo-root `.env` file is also read (`cp .env.example .env`). Values in that file win over the process environment. Never commit `.env`.

### 2. Start the dashboard

```bash
./scripts/start.sh
```

Open [http://localhost:8085](http://localhost:8085).

### 3. Live-test agents

Open **Agents**. For each agent you want to use, click **Live test**. Ignore a Gemini trusted-folder remark for now.

![Agents live test succeeding for Codex CLI](docs/walkthrough/03-agents-live-test.png)

### 4. Launch a batch

Open **Launch batch**. Pick tasks, languages, agents, and other settings, then review the fixed and varying parameters and launch the new runs.

![Launch batch with agents, run counts, and Launch 18 runs](docs/walkthrough/launchbatch.png)

### 5. Watch it run

Open **Live monitor**. That is the live view of the batch: stream, tokens, and code health as each run proceeds.

![Live monitor for a running batch with per-run stream, tokens, and status](docs/walkthrough/livemonitor.png)

### 6. Build a comparison

When runs have finished, open **Batches** or **Runs**. Select a batch or some runs, then **Add to new comparison** or **Add to existing**. Open that comparison under **Comparisons**.

![Batches page adding a finished batch to a new comparison](docs/walkthrough/batchselect.png)

Use **Overview** for the agent × language heatmap (time, cost, lines changed, tokens, performance, ...). Use **Explore** for charts. Filters at the top change which runs count.

![Comparison heatmap of agent × language development time](docs/walkthrough/comparisons.png)

### 7. Measure generated-code performance

Launching a batch does not time the generated code. After runs exist, open **Performance** (sidebar), or the **Performance** tab on a comparison. Pick some batches, runs, or a comparison, set harness parameters, and measure. You can rerun with different settings; each pass is stored on the run.

Then go back to the comparison heatmap and pick a runtime metric (wall time, RSS, p95, …).

---

## Research question

How do programming languages affect the correctness, development cost, token consumption, and runtime performance of software produced by AI coding agents?

## What it measures

- **Correctness** — build outcome, visible and hidden tests, pass rate, and failure category
- **Agent development time** — wall-clock time for the coding agent
- **Token usage** — input, output, cached, and reasoning tokens when a CLI reports them
- **Monetary cost** — provider-reported cost when available; otherwise an explicitly labeled estimate, or `null` for subscription usage
- **Generated code characteristics** — lines added/removed, files changed
- **Runtime performance** — latency percentiles, throughput, and memory when a task defines a workload
- **Reliability across repeated attempts** — independent repetitions with immutable run IDs

Unavailable metrics are stored as `null` with an explanation. Provider-reported, measured, derived, and estimated values are distinguished.

## Supported agents and languages

| Agent | Adapter status | Notes |
| --- | --- | --- |
| Cursor Agent CLI | Implemented | `agent -p --output-format stream-json`. Auth: `CURSOR_API_KEY` or `agent login`. |
| OpenAI Codex CLI | Implemented | `codex exec --json`. Auth: existing login, `CODEX_API_KEY`, or `OPENAI_API_KEY`. |
| Claude Code CLI | Implemented | `claude -p --output-format stream-json`. Auth: `claude auth login` or `ANTHROPIC_API_KEY`. |
| Gemini CLI | Implemented | `gemini -p --output-format stream-json`. Auth: CLI login, `GEMINI_API_KEY`, or `GOOGLE_API_KEY`. |

| Language | Task execution | Notes |
| --- | --- | --- |
| Java | Implemented | Maven compile + JUnit 5 |
| Python | Implemented | `python3 -m unittest` |
| TypeScript | Implemented | Node.js test runner with type stripping |

Open **Skills / MCP / Tools**, choose a language, and enter an HTTPS repository URL under **Import from Git**. You can also put `SKILL.md` in `skills/<language>/<skill-id>/` or in the local folder shown on that page. Git imports record the full commit and every selected skill records a content fingerprint. See [Language skills](skills/README.md) for import and refresh options.

For a trusted local MCP server JAR, use the [MCP setup instructions](mcp/README.md). **Skills / MCP / Tools** also shows the active folders and connection steps. The application stores the selected managed JAR's SHA-256 with the run.

Integrations are **implemented** at the adapter and task-runner level. A given machine still needs the CLI installed and authenticated before that agent can produce a real attempt. Enhanced agent tooling options are **planned**.

## Prerequisites

- JDK 25 (or another supported JDK 17+)
- Maven 3.9+
- Node.js 22+ (frontend build and TypeScript tasks)
- Python 3.10+ (Python tasks)
- Git
- At least one coding-agent CLI you intend to benchmark

Frontend hot-reload during UI work:

```bash
./scripts/dev.sh
```

Backend API: `http://localhost:8085` · Vite: `http://localhost:5173`.

## Configuration

Preferred: export keys in the environment of the process that starts the dashboard (`export ANTHROPIC_API_KEY=…` in that shell, a systemd unit, direnv, and so on).

The app also reads a repo-root `.env` file so a local checkout can keep keys out of the shell history. Values in `.env` win over the process environment. Process environment is used only when the file does not set that key. The file is re-read on each Live test and run — no dashboard restart after you save it. Never commit `.env`.

```
ANTHROPIC_API_KEY
OPENAI_API_KEY          # Codex also accepts CODEX_API_KEY
GEMINI_API_KEY          # or GOOGLE_API_KEY
CURSOR_API_KEY
ALB_DATA_DIR            # optional, default ./data
```

Each adapter uses the official CLI mechanism:

- Cursor: `CURSOR_API_KEY` from [Cursor Dashboard → API Keys](https://cursor.com/dashboard), or `agent login`. Cursor IDE login is not the `agent` CLI.
- Codex: `codex login`, `CODEX_API_KEY`, or `OPENAI_API_KEY`
- Claude Code: `claude auth login` or `ANTHROPIC_API_KEY`
- Gemini: `GEMINI_API_KEY` / `GOOGLE_API_KEY`, or Gemini CLI Google login. Gemini CLI 0.72+ also reads `~/.gemini/settings.json` `security.auth.selectedType` = `gemini-api-key`.

Existing authenticated CLI installations are reused. The UI reports whether each agent is installed and authenticated, installed but unauthenticated, missing, or failing to start.

The framework keeps provider keys out of evaluation processes and filters stored outputs and exports for credentials. Use the shareable data audit before publishing diagnostics.

### Codex CLI on a company-managed Mac

Open Terminal and check that Codex is available and which sign-in method it is using.

```sh
codex --version
codex login status
```

If `OPENAI_API_KEY` and `CODEX_API_KEY` are both unset in the shell and the repo's `.env`, the dashboard can reuse your Codex CLI's ChatGPT session. If the status says `Logged in using ChatGPT`, start the dashboard from the same macOS account and Terminal environment, then open **Agents → Codex → Live test** to check that the CLI can run a request.

If you're signed out, run `codex login` and complete the browser sign-in with the ChatGPT account and workspace approved for your work. If the browser callback is blocked and your workspace permits device sign-in, use `codex login --device-auth` and follow the prompts. Check `codex login status` again, then run **Live test**. [Codex authentication guide](https://learn.chatgpt.com/docs/auth?surface=cli)

## How benchmarks work

Task → Agent → Generated solution → Tests → Performance evaluation → Results.

For each attempt the orchestrator:

1. Creates an immutable run record and captures configuration plus environment.
2. Creates a fresh workspace from the task fixture. Hidden acceptance tests are not copied into the agent workspace.
3. Starts the selected coding agent non-interactively in that workspace.
4. Stops the agent, preserves the repository, and evaluates a separate copy that includes hidden tests.
5. Optionally runs a performance workload.
6. Stores metrics, artifacts, transcripts, and diffs.

Independent attempts never reuse another attempt's generated code. Hidden tests remain inaccessible until final evaluation. Acceptance and performance evaluation can be re-run from a stored workspace without calling the agent again.

## Example results

No benchmark results are checked into this repository. After your first successful local run, the **Results** page and `data/artifacts/` contain the real attempt. Treat early numbers as exploratory: report the sample size, and do not infer language superiority from a handful of tasks.

## Methodology and fairness

- Task families share equivalent functional requirements and acceptance criteria across Java, Python, and TypeScript. Solutions may be idiomatic to each language.
- Each language uses its own toolchain (Maven/JUnit, CPython unittest, Node test runner).
- Agent version, model identifier, runtime versions, and environment data are stored per run.
- Visible tests may be used by the agent; hidden tests are applied only during evaluation.
- Performance workloads are deterministic loops over the implemented API. CPU time is not treated as electricity consumption.
- Baseline tooling is the vendor CLI default. The `enhanced` profile is reserved and does not add extra MCP servers in this prototype.
- Known sources of bias include task selection, prompt wording, CLI defaults, local hardware, model nondeterminism, and differences in bundled agent tools.

HumanEval (MIT) and MultiPL-E were reviewed as public sources. MultiPL-E's machine-learning training restriction and function-completion shape are a poor fit for repository-level agent evaluation, so this prototype ships original equivalent task families instead of importing those datasets.

## Architecture

See [Architecture](docs/ARCHITECTURE.md) for the current system and the planned refactoring, including historical run reuse and shareable data.

## Reuse and share run history

The app upgrades older SQLite databases on startup. In **Design experiment**, create or edit an experiment, then select existing runs and batches or define a matrix under **Parameter coverage**. **Use only finished runs** starts checked. Saving an experiment never queues work. In the coverage view, **Run missing** queues the shortfall across combinations, and **Run more** queues the specified number for one combination. Older runs with incomplete settings appear as unverified. Their original batch, metrics and available artifacts stay linked.

Stop the dashboard before preparing or checking a dataset. From the repository directory, build and check a shareable copy with:

```sh
python3 scripts/share_data.py prepare data /tmp/alb-shareable
python3 scripts/share_data.py audit /tmp/alb-shareable
```

Use `--identities-file` before the subcommand to supply additional operator names, aliases or machine names, one per line. The report lists omitted content and artifact references withheld during cleanup. Review included free-form text before publishing because a scanner cannot identify every name or arbitrary secret. The prepared copy excludes workspaces and other private runtime files.

For GitHub, use the prepared directory as the dataset and review its contents for credentials, personal information, and material you have permission to publish. The normal checkout ignores the active data and private runtime directories.

To make the sanitized copy the active local dataset, run `python3 scripts/share_data.py install data` with the dashboard stopped. This verifies the replacement and moves the original tree to the ignored `data-private/legacy-data/` directory. Keep that directory private. Older workspaces are still available locally for evaluation. New workspaces and agent settings are stored under `data-private/`.

## Adding agents, languages, and tasks

- **Tasks:** add a directory under `tasks/` with `task.json`, `prompt.md`, `spec.md`, and `languages/<id>/`. Register the directory in `tasks/catalog.json`. No application code change is required.
- **Languages:** add a language folder and a `LanguageId` plus command runner mapping if the language is new.
- **Agents:** implement `AgentAdapter` using only documented CLI flags, then register it as a Spring component.

## Limitations

- Small samples are exploratory. Model behavior is nondeterministic.
- Results depend on task selection, tooling, environment, and agent configuration.
- Token and cost fields are only as accurate as the CLI JSON the vendor emits. Subscription sessions do not get an invented invoice amount.
- Docker isolation for untrusted solution execution is prepared for, but the prototype evaluates with local processes after stripping secrets.
- Official CLIs change flags; adapters should be re-verified against vendor docs before publication-quality experiments.

## Roadmap

- Additional agents and languages
- More task categories and public datasets with verified licenses
- Java-specific tooling / MCP experiments under the `enhanced` profile
- Stronger statistical analysis and paired comparisons
- Optional recommendations for agent/language selection, labeled as advice rather than proof

## Contributing

Reproducible changes are expected: include task versions, evaluator versions, and the commands used to run experiments. Do not commit secrets, generated workspaces, or fabricated result tables. Open an issue or pull request against [github.com/lizeraes/agent-language-benchmark](https://github.com/lizeraes/agent-language-benchmark).

## License

License to be determined. No open-source license has been approved for this repository yet.

## Maintainer and attribution

Maintained through [github.com/lizeraes/agent-language-benchmark](https://github.com/lizeraes/agent-language-benchmark).

Charts and exports include the footer:

**Agentic Language Benchmark · github.com/lizeraes/agent-language-benchmark**

This project is independent research tooling. It is not sponsored, endorsed, or maintained by Oracle or by the vendors of the coding agents it can invoke.
