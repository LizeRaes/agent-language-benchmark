# Refactoring: General-purpose agentic software engineering experiment framework

## 1. Objective

Evolve the existing language benchmark into a general-purpose experimental research framework for agentic software engineering.

The framework must allow researchers to configure, execute and analyze experiments involving arbitrary combinations of coding agents, models, languages, tasks, skills, tools, platform features and execution environments.

It must support future aggregation and federation of historical experimental data across users, installations, teams and time.

Preserve the existing visual identity, execution capabilities and statistical analysis functionality wherever practical.

The current application uses a Java 25 and Spring Boot 4 backend, a React, TypeScript and Vite dashboard at `http://localhost:8080`, and SQLite via JDBC with SQL migrations and file-backed artifacts. The orchestration layer uses isolated workspaces and agent CLI adapters for Cursor, Codex, Claude Code and Gemini. Evaluation runs without provider credentials. Run records live in `data/alb.sqlite`, with diagnostics in `data/artifacts/`.

The original goal diagram is referenced as `docs/goal-architecture.png` in the refactoring brief. This checkout and its Git history do not contain the image. Keep the original PNG at that path when it is recovered and embed it here.

## 2. Architectural principles

- Every configurable experimental input is an independent parameter.
- A parameter may be fixed in one experiment and varied in another.
- Interventions are deliberately varied parameters or configurations, not a separate hardcoded category of run inputs.
- Distinguish intended interventions from other varying parameters, such as workloads, and from incidental differences in execution provenance.
- Language must remain language. Never encode skill, tooling, runtime or other configuration into a language identifier.
- A batch generates runs. An analysis selects runs. Analysis must not fundamentally depend on runs belonging to the same batch.
- Every run must be independently interpretable from its stored configuration, provenance, measurements and artifact references.
- Prefer incremental evolution of existing components over wholesale replacement.

## 3. Generic parameter registry

Introduce a centralized, extensible registry of experimental parameter definitions.

Each parameter definition should support:

- Stable machine-readable identifier.
- Human-readable label and description.
- UI category and display order.
- Data type and validation.
- Available values or a mechanism for discovering them.
- Default value.
- Applicability and compatibility constraints.
- Whether it is currently supported by the execution engine.
- Whether a selected value represents an individual value or a configuration bundle.
- Stable serialization and versioning where necessary.

The registry should drive batch configuration, experiment planning, run configuration display, filtering and analytics.

Avoid maintaining separate hardcoded lists of experimental dimensions in each of these components.

Initially, define the following parameters.

### Workload

- Task family.
- Task version or revision.
- Programming language.

### Coding agent

- Agent.
- Model.
- Reasoning effort.
- Agent configuration.
- Sandbox or permission configuration.
- Search availability.

### Skills, tools and instructions

- Skill configuration.
- MCP server configuration.
- Additional tool configuration.
- Custom instructions or rules, including future AGENTS.md support.
- Tooling profile, where genuinely meaningful.

### Platform

- JDK or language runtime.
- Runtime version.
- Language features, including preview features.
- Build tool configuration.
- Dependency configuration.
- Execution environment.

Parameters not yet implemented must be marked as unsupported or coming soon.

Do not implement all these capabilities as part of this refactoring. Establish the extensible architecture and expose the intended capabilities honestly in the UI.

## 4. Parameter configurations and bundles

Support parameters whose values consist of multiple components.

For example, a skill configuration might contain:

- No skills.
- One specific skill.
- Multiple skills together.

Similarly, an MCP configuration might contain zero, one or several servers.

Distinguish selecting multiple alternative configurations for an experiment from selecting multiple components within one configuration.

For example, selecting Skill A and Skill B as alternatives should generate separate runs. Selecting a configuration containing Skill A and Skill B should generate a run in which both are enabled.

Do not implicitly generate every possible subset of selected skills or servers.

For the initial implementation, retain the existing single-skill configurations and baseline. Design the data model to accommodate bundles later.

## 5. Run data model

Introduce a versioned, self-contained run representation with four clearly separated categories.

### A. Input parameters

The complete immutable configuration requested for the run, including all selected experimental parameter values and relevant execution settings.

### B. Execution provenance

Information about what actually executed:

- Globally unique run identifier.
- Experiment or batch identifier.
- Repetition identifier.
- Start and end timestamps in UTC.
- Framework revision and schema version.
- Task revision or content fingerprint.
- Skill, instruction and tool configuration revisions or fingerprints.
- Agent CLI version.
- Requested and resolved model identifiers, where available.
- Requested and resolved runtime versions.
- Execution environment and environment fingerprint.
- Evaluator revision and configuration.
- Relevant authentication or billing mode, without credentials.

Preserve experiment-relevant environment information, including OS and architecture, resource limits, toolchain versions and the execution isolation mode. Record portable paths relative to the run, task or repository. Keep account names, machine names, home directories, credential values and other personal identifiers out of the structured provenance.

Record which sources and revisions were used to resolve task inputs, prompts, skills, rules, tools, dependencies and evaluator settings. Preserve the selected options and safe content or versioned references wherever available. Compute shareable fingerprints from public or sanitized content and record what was fingerprinted. Represent credential requirements by their purpose and authentication mode. Mark redacted or unavailable context explicitly so a later experiment can account for it.

### C. Output metrics

Preserve the existing metrics model, including:

- Metric identifier.
- Value.
- Unit.
- Measurement source.
- Explanation.
- Availability.

Keep measured, provider-reported, derived and estimated values distinguishable.

Unavailable measurements must remain unavailable rather than being represented as zero.

### D. Diagnostic artifacts

Preserve existing artifacts, logs, events, command records, generated code, diffs and evaluation reports.

Artifact references should be portable or resolvable relative to the run's artifact storage location.

Keep raw artifacts separate from structured metadata so that future federation does not require sharing proprietary source code or sensitive traces.

## 6. Configuration immutability

Fix the current dependence on mutable global agent settings during execution.

At experiment planning time, resolve and snapshot all relevant execution settings for each run.

These include model settings, sandbox configuration, search settings, extra arguments and other applicable agent configuration.

A settings change after launching a batch must not silently change the configuration of its queued runs.

Record actual resolved execution information separately when it becomes available.

Do not persist secrets, authentication tokens or unredacted credentials.

Maintain existing redaction and isolation safeguards.

## 7. Persistence and migration

Use the existing SQLite persistence architecture and `config_json` where appropriate.

Do not introduce a new database technology or unnecessary storage infrastructure.

Establish one canonical representation of experimental parameters. Existing database columns may remain as compatibility or indexed projections, provided they cannot silently diverge from the canonical configuration.

Introduce a schema migration or compatibility reader for historical runs.

Preserve existing run IDs, batches, comparisons, metrics, events, performance sessions and artifact references.

Convert historical language/skill representations into independent parameters wherever the original data supports that conversion.

Use the historical run row, `config_json`, environment JSON, batch request and available artifacts to recover documented inputs and provenance. Record the source of recovered fields where it affects interpretation. A current default, local runtime or repository revision is not evidence about a historical run.

Do not invent missing historical provenance.

Distinguish:

- Explicitly disabled or absent.
- Not applicable.
- Unknown or not recorded.
- Redacted or withheld.

Support reusing selected historical runs as evidence in a new experiment alongside newly executed runs. Store membership by original run ID, with a unique membership per experiment and a distinction between carried-over and newly executed results. Keep the original batch as execution provenance. An existing run can be selected in multiple experiments without duplicating metrics, rewriting its origin or running the agent again. Reuse the comparison membership pattern where it fits. Show reused and planned runs in preview and context summaries, and keep reused runs out of the execution queue, cost estimates for new work and repetition counts for newly planned attempts. Explicitly rerunning a known configuration creates a new run ID and records its source.

Expose historical input and provenance gaps before reuse. A completed run can contribute recorded measurements even when it lacks parameters needed for an exact rerun. Keep incomplete runs and their diagnostics readable, and label absent measurements explicitly. Never count the same run more than once in an analysis selection.

Make the migration repeatable and verify it on a copy of the historical dataset before applying it in place. Check SQLite integrity and foreign keys, preserve identifiers and relationships, compare run and metric counts, and verify that included artifact references still resolve. Keep a private rollback copy outside the shareable data directory until migration is verified.

Update JSON export to include the complete versioned run representation.

Prepare CSV export to expose independent experimental parameters and metrics consistently.

Actual federation, remote storage and distributed querying are outside the scope of this implementation.

### Credential and personal-data handling

The shareable `data/` tree must be safe to hand off as a whole. Treat agent and evaluator stdout and stderr, transcripts, generated code, diffs, prompts, command arguments, configuration, event payloads, reports, copied files, exported records, and database backups as possible sources of credentials and personal information. Apply the same rules to filenames, directory names and metadata. Files needed for local execution that cannot meet those rules belong in a private runtime location outside the shareable tree. This includes raw workspaces, tool state, Git metadata and unsupported binary or archive contents. A manifest records omitted items by safe reference and reason.

Prevent sensitive writes using structured allowlists for metadata and sanitization before persistence for text, JSON, JSONL, reports and copied artifacts. Cover known runtime credentials and generic credential forms, including tokens, password fields, connection URLs, authorization headers and private keys. Remove personal names, emails, usernames, hostnames, home-directory paths and account identifiers. Use portable paths and explicit redaction markers while retaining experimental values and the shape of the record. Use only sanitized diagnostics in Live and export views. Keep sensitive values out of findings and migration logs.

Clean the existing installation's SQLite records and artifacts as well as future writes. Inventory the entire shareable tree, including backups, archives, hidden files, sidecars and nested workspaces. Rebuild the shareable database from sanitized logical records so deleted values cannot persist in free pages, WAL files or journals. Regenerate clean backups and artifact hashes from the sanitized contents. Exclude content the scanner cannot inspect or confidently sanitize. If a sensitive input must be supplied to reproduce a run, record its role or parameter name and require the researcher to supply it locally.

Provide a local shareability check that reports its coverage and blocks approval of a shareable tree when it finds a leak, an uninspectable file or an unexpected file type. Validate the checker with synthetic secrets and identities across metadata, command arguments, logs, database backups and multiple file formats. Free-form text may contain identifiers the scanner cannot recognize, so review the included free-form artifacts before publishing. Keep `data/` ignored by Git.

## 8. Generic experiment planning

Refactor `ExperimentPlanner` to generate combinations from registered experimental parameters.

Preserve existing execution semantics and capabilities.

Support:

- Multiple selected values per supported parameter.
- Cartesian product generation.
- Fixed parameters.
- Repetitions.
- Compatibility constraints.
- Exclusion of invalid combinations.
- Existing concurrency and timeout controls.
- Existing batch wall-clock limits.

Compatibility examples:

- A task must support the selected language.
- A skill must be applicable to the selected language.
- A model must be compatible with the selected agent.
- Unsupported parameter values must not be accepted for execution.

Do not apply one arbitrary model list indiscriminately to every selected agent.

Provide a planner preview that reports:

- Fixed parameters.
- Varying parameters.
- Number of valid parameter combinations.
- Number of excluded combinations and their reasons.
- Repetitions per combination.
- Total planned runs.

Use the same planning logic for preview and execution to avoid inconsistent run counts.

Preserve existing performance-pass behavior.

Do not imply that the existing cost budget is enforced until actual enforcement is implemented.

## 9. Batch launch UI

Update the existing `SetupPage` into a generic experiment configuration interface.

Retain the existing dashboard's styling and visual language.

Organize parameters into logical sections:

- Workload.
- Coding agent.
- Skills, tools and instructions.
- Platform and environment.
- Execution controls.

Use compact multi-selection dropdowns with checkboxes for experimental parameters.

Requirements:

- Support selecting one or multiple values.
- Clearly display selected values.
- Support selecting and deselecting all compatible values where useful.
- Show explicit baseline options, such as Without a skill and Without MCP.
- Update dependent options based on compatibility.
- Provide sensible defaults.
- Avoid ambiguous empty selections that silently mean all values.
- Disable unsupported parameters and label them Coming soon.
- Make supported values discoverable from the parameter registry and existing catalogs.

Provide optional fields for experiment title, research question and hypothesis.

Display an automatically updated experimental context summary below the parameter selectors.

The summary must have two columns:

**Fixed parameters:** parameters with one effective value.

**Varying parameters:** parameters with multiple effective values.

Display actual selected values rather than only parameter names.

Also display planned combination count, repetition count, excluded combinations and total run count.

The researcher should be able to understand the experimental design before launching it.

## 10. Reusable experimental context component

Create a reusable component that summarizes the experimental context for any set of runs.

Use it in:

- Batch launch preview.
- Batch details.
- Comparison and analysis pages.
- Future federated run selections.

For an executed selection, derive fixed and varying parameters from the actual stored run configurations, not only from the original batch request.

Distinguish:

- Intended experimental variation.
- Observed variation.
- Unexpected differences in execution provenance.
- Missing or unknown configuration information.

Flag potentially important differences such as differing model snapshots, task revisions, evaluator versions or runtime builds.

Do not describe a parameter as controlled merely because its recorded value is unknown for every run.

Allow provenance details to be expanded without cluttering the primary summary.

Launch batch configures new execution. Design experiment edits a saved comparison's evidence, either by selecting batches and runs or by describing a parameter matrix. Coverage counts distinguish verified finished runs, verified work in progress, and possible historical matches with incomplete provenance. The finished-runs filter defaults on. Saving updates the comparison without executing work. Follow-up actions queue either the remaining shortfall or an explicit number of additional runs for a selected combination in a separate batch linked to the design.

## 11. Analytics architecture

Generalize the existing `ComparisonEngine` and associated frontend components.

Preserve the existing statistical and decision-support capabilities, including weighting, confidence intervals, low-evidence warnings, per-success measurements, Pareto analysis and interaction notes where applicable.

Replace hardcoded grouping dimensions with registered experimental parameters.

Language, skill, agent, model, task and other parameters must be independently selectable.

An analysis must support selecting runs from one or multiple batches.

Provide:

- Filtering by any available input parameter.
- Filtering by relevant execution provenance.
- Selection of output metric.
- Selection of primary comparison dimension.
- Selection of secondary grouping dimension.
- Selection of aggregation method.
- Selection of baseline where meaningful.
- Access to individual underlying runs.

When additional parameters vary outside the selected visualization dimensions, identify that variation explicitly.

Allow users to filter, stratify or deliberately aggregate across those dimensions.

Do not silently pool incompatible experimental configurations.

Distinguish missing combinations from combinations with failed runs.

## 12. Analytics visualizations

Retain the existing heatmap/tile visualization as a first-class analysis mode.

Provide a common visualization configuration shared across visualization types.

### Heatmap

The user selects:

- Output metric for cell values.
- Horizontal input parameter.
- Vertical input parameter.
- Aggregation method.
- Optional baseline.
- Filters for other parameters.

Each tile should display the aggregated metric and available sample count.

Where practical, preserve existing visual indications of evidence strength and uncertainty.

Use appropriate color direction for the selected metric. Lower cost and higher correctness, for example, have different interpretations.

Missing combinations must be visually distinct from zero-valued measurements.

Allow drilling down from a cell into its contributing runs and diagnostics.

### Grouped bar charts

Support the same output metric, comparison dimension, grouping dimension, filters and aggregation settings.

Include uncertainty and sample sizes where available.

### Tabular view

Provide the same comparison data in a readable table, including sample counts and available statistical information.

### Future visualization capabilities

Prepare the architecture for:

- Individual-run scatterplots.
- Distribution plots.
- Baseline-relative improvements.
- Longitudinal charts.
- Diagnostic breakdowns.
- Aggregate and federated analysis.

These future visualization types need not be implemented in this iteration.

## 13. Future federation requirements

Design the run representation so that independently executed runs can eventually be imported, indexed, deduplicated and queried together.

Ensure that:

- Run identifiers are globally unique.
- Parameter identifiers have stable semantics.
- Configuration values and relevant content revisions can be compared across installations.
- Metrics have explicit units and measurement definitions.
- Timestamps and execution provenance support historical analysis.
- Missing historical metadata remains identifiable.
- Independent repetitions are not accidentally deduplicated merely because their configurations match.

Distinguish a run's identity from a fingerprint of its experimental configuration.

No central service, distributed database or federation implementation is required now.

## 14. Implementation sequence

| Area | Existing integration points |
| --- | --- |
| Planning and snapshots | Use `ExperimentPlanner`, `ExperimentService`, `RunOrchestrator`, `AgentSettingsStore`, `TaskCatalog` and `SkillCatalog`. Snapshot settings before queueing. Record observed details through `EnvironmentManifest` and the existing agent adapters. |
| Historical migration and reuse | Use `SchemaMigrator` and `RunRepository`. Model experiment membership after `comparison_runs`, with the original batch retained on the run. Update `RunViews`, `RunController` and `ExportController` to read the versioned representation. |
| Preview and launch | Extend `POST /api/experiments/plan` and `POST /api/experiments/run` through `ExperimentController`. Return compatible selections, exclusions, counts and historical provenance gaps. Use these responses in `SetupPage.tsx` and show carried-over results in `BatchesPage.tsx`. |
| Data protection | Extend protections in `SecretRedactor`, `CommandRunner`, `AbstractCliAdapter`, `LiveProgressService`, `ArtifactStore` and `DatabaseBackupService`. Review the raw-file copy path as well as text writes. Move execution-only storage through `WorkspaceService` and `AlbProperties`. |
| Regression coverage | Extend the existing planner, persistence, comparison membership, redaction and workspace isolation tests. Add focused migration, experiment reuse, restart and shareability cases. |

### Stage A — Data model and execution foundation

1. Inspect existing data models, planner, persistence and execution settings.
2. Introduce the parameter registry and canonical run configuration.
3. Implement configuration snapshotting.
4. Update persistence, historical compatibility and run membership. Rehearse the migration against a copy of the restored database.
5. Generalize experiment planning.
6. Preserve existing workspace preparation, execution and evaluation. Sanitize diagnostic writes and existing data, then verify the shareable tree and keep raw working files private.
7. Add and run focused regression tests.

### Stage B — Batch configuration UI

1. Update the launch page to use multi-selection parameter dropdowns.
2. Add supported and coming-soon parameters.
3. Implement compatibility-aware option selection.
4. Add the experimental context summary.
5. Add accurate planner preview and run counts.
6. Add historical run selection and show carried-over results, newly planned attempts and material provenance gaps in the launch preview and batch details.
7. Verify existing baseline and skill-enabled experiments, including one experiment using carried-over results.

### Stage C — Analytics

1. Generalize comparison dimensions and filtering.
2. Add the reusable experimental context component to analysis pages.
3. Restore or update heatmaps using independent input parameters.
4. Update grouped bar charts and tabular views.
5. Preserve existing statistical capabilities and validate aggregation behavior.

### Stage D — MCP integration, subsequent work

Implement MCP as an independently configurable experimental parameter using the new architecture.

Support per-run MCP configuration without modifying global user configuration.

This is a subsequent task. Do not implement MCP during the initial architectural refactoring.

## 15. Testing and acceptance criteria

The initial refactoring is successful when:

- Java remains Java regardless of selected skill.
- Baseline and skill-enabled runs have distinct skill configurations.
- Existing tasks and agent adapters remain usable.
- The planner generates the expected valid combinations.
- Incompatible combinations are excluded and explained.
- Agent settings are snapshotted before execution.
- Existing historical runs remain readable.
- Missing historical metadata is not fabricated.
- A rehearsal preserves the restored dataset's 199 run IDs and associations, including its 30 experiments and 9 comparisons. Artifact integrity checks account for all included and withheld files.
- The same historical run can be reused across experiments without being queued, duplicated in a selection, moved from its original batch or charged as new work.
- New and migrated records preserve safe experimental inputs and provenance. The shareability check catches seeded credentials and personal information in stored output, databases and backups and excludes uninspectable content.
- Run exports contain complete available configuration and provenance.
- The batch launch page exposes supported and planned parameters.
- Multi-selection dropdowns work correctly.
- The experimental context summary updates correctly.
- Unsupported parameters cannot accidentally influence or enter execution.
- Existing workspace isolation and hidden-test safeguards remain intact.
- Tests verify the new architecture and existing critical behavior.

For the analytics stage, additionally verify that:

- Skill and language can be independently filtered and grouped.
- Any supported pair of distinct input dimensions can drive a heatmap.
- Any compatible output metric can be selected.
- Missing cells are distinguishable from zero values.
- Statistical calculations remain correct.
- Unexpected variation and incomplete provenance are visible.

## 16. Scope and working instructions

First inspect the current implementation and produce a concise implementation plan identifying affected classes, migrations, API contracts, frontend components and tests.

Identify any design conflicts or unnecessary complexity in this specification before implementation.

Prefer the smallest coherent architectural changes that establish the intended abstractions.

Implement Stage A and Stage B first. Stop at a reviewable checkpoint and report test results, outstanding issues and deviations from the specification.

Stage C is specified now to guide architectural decisions, but may be implemented separately after reviewing the foundation.

Temporary breakage of existing analytics views during the refactoring is acceptable. Loss or corruption of historical data is not.

Do not implement actual federation, remote execution, advanced AI diagnostic analysis or new infrastructure services.

Do not introduce unrelated features or perform broad stylistic rewrites.

Do not push changes to a public repository.

Document architectural decisions, limitations and follow-up work in the repository.

## Benchmark methodology notes

These are considerations for comparative studies. Which ones matter depends on the research question and chosen controls.

| Potential problem | Recommended solution |
| --- | --- |
| Different task difficulty | Match exact equivalent benchmark tasks across languages. |
| Agent version changes | Record and filter agent and model versions. |
| Different underlying models | Separate agent effectiveness from model effectiveness where the experimental design permits it. |
| Failed runs excluded from costs | Include their consumption in cost-per-success metrics. |
| Different repository sizes | Record starting LOC, file count, and complexity. |
| Different language verbosity | Don't interpret absolute lines changed as an independent quality measure. |
| Different tokenizers | Track monetary cost alongside tokens and token categories. |
| Runtime measurement noise | Use controlled environments, warm-up, and repeated measurements. |
| Too few independent tasks | Report uncertainty and prioritize broader task coverage. |
| Different implementation quality | Use equivalent acceptance tests and correctness requirements. |
| Agent modifies tests to pass | Use protected, independently executed acceptance tests. |
| Benchmark overfitting | Validate recommendations on held-out benchmark tasks. |
