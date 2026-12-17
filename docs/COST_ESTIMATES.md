# Cost and time estimates

Launch batch and Design comparison show the forecast for the runs you selected to launch, including repetitions. Existing runs linked to a comparison add no new launch cost. Live monitor shows spend so far and the projected total for the visible batch or runs. Estimated time is total agent work across attempts. Parallel workers can perform that work in less wall time. Queueing, acceptance tests, and performance measurement are outside the forecast.

## Cost for an existing run

1. Use the provider's reported cost when available. Otherwise price the recorded token breakdown using the run's model and published API rates. If the run used an unreported default model, use the agent's reference rate from the price book.
2. A run cancelled or skipped before the agent starts costs $0. Queued runs also show $0 spent so far and keep their full forecast.
3. For an interrupted or still-working run with no priced usage, multiply its elapsed agent time by historical cost per second. Use comparable finished runs with both cost and duration, dividing their total cost by their total duration. If no comparable record contains both, divide the independently forecast full-run cost by forecast duration. A finished implementation with missing price data uses the full-run cost forecast. The live agent clock handles pauses. When interrupted runs have incomplete timing or timestamps beyond the recorded limit, use the last agent event if available. Cap timestamp-derived durations at the configured limit when known. A started run with no usable timing falls back to the estimated duration.

The sidebar counts runs under the local date of their agent start, or creation date if they never started. It includes inferred spend and shows how many costs were inferred. Archived runs still count toward money spent. Archived, cancelled, timed-out, and infrastructure-failure runs are excluded from the cost reference history.

New runs record active agent time from prompt dispatch through CLI completion, with pauses deducted. The estimator prefers this measurement over elapsed wall time.

## Reference runs for forecasts

Cost and duration use the same search order, using only records with the metric needed. The estimator starts with finished runs of the same task across languages. If there are none, it tries the task category, then any task. Within that pool, it prefers the same coding agent when present, then the same skill selection, then the same MCP selection. A filter is applied only if at least one usable record remains. Recorded absence of a skill or MCP server is a matchable choice. A missing historical value is not evidence that the option was disabled.

The forecast uses the arithmetic mean within the selected cohort. If the database has no usable cost history, it assumes 10,000 input tokens and 2,000 output tokens at the selected model's or agent's reference rate. If the price book has no applicable rate, it uses $0.06 per run. It assumes 60 seconds where there is no duration history. Launch previews label when these starting assumptions contribute to the total.

Coding tasks shows expected agent time per run using the arithmetic mean across all eligible runs for the task, pooling agents, languages, and settings. The catalog shows the sample count and whether it used the task, its category, all tasks, or the 60-second default.

For duration forecasts, use completed runs in the selected task or fallback pool when available. If the pool only has timed-out runs, use 1.5 times their recorded agent duration. Timed-out runs do not supply historical cost samples. The per-run agent budget starts when the prompt is dispatched. Workspace setup and acceptance tests have their own timing.

## Pricing maintenance

These estimates are planning figures with no guarantee of cost, runtime, or invoice amount. Subscription access and provider billing can differ from API list prices. Inferred figures remain operational estimates and do not replace stored provider or token measurements in comparative statistics.

Check the published rates **daily** to keep estimates current, and update the versioned price book when vendors change their prices or reference models. See the [maintenance guide](MAINTENANCE.md) for rate sources and verification steps.
