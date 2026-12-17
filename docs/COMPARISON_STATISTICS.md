# Comparison statistics

## Which runs count

**Combinations tested** groups linked runs by task, declared task version, language, agent and model, skill and MCP revisions, runtime and JDK versions, tooling, and other captured inputs. By default, the Overview pools JDK versions by major release and stable CLI patch releases by agent and major/minor release. **Pooled versions** lists the exact versions in each group. Run details retain the original version and task fingerprint. A recorded value such as **Without MCP** is distinct from an unknown value in older data. Archived runs are excluded. Pending or ineligible members can appear in the combination count. **Included in results** shows the completed evidence eligible for analysis.

Run time limits, performance tracks, and launch harness settings are kept in the run record. Attempts that timed out and runs from batches with a timed-out status are excluded from comparison results. The **Timeouts** section appears when the comparison contains those exclusions.

Suggestions come from saved plan matches with compatible provenance and from exact matches to recorded configurations already included in the comparison. The candidate list starts unchecked. A candidate contributes only after it has been added. Additional data sources can supply candidates once the federation workflow is defined.

The local historical dataset was curated using operator-confirmed defaults for model selection and agent settings, with no skill or MCP. The migration uses per-run CLI telemetry when available and can use a verified installed version when the operator confirms it matches. The configuration records which values were backfilled, and the original model snapshot is retained. For a restored copy of this dataset, use [curate_legacy_runs.py](../scripts/curate_legacy_runs.py) to preview the changes. Use `--apply` to back up the database and write them, and `--cli-version` for a verified version that the dashboard cannot see.

## Which charts appear

- Each variable of interest that varies produces a bar chart. Other varying inputs form the matching sets, including eligible inputs without their own chart.
- With at least two varying inputs, a heatmap appears above the bars. It fills the row and column axes from the variables of interest in the configured order, then uses other varying inputs in that order if any axis is still open. Each column has its own baseline measurement, and any remaining varying inputs form matching sets within the column. The **Across matched columns** summary gives each column equal weight and uses columns that have a result at every measured row.
- Model and CLI settings belong to an agent, task details belong to a task, and runtime versions belong to a language. These become independent chart axes only when they vary within that parent. They are still recorded in the combinations.

Cost defaults to the list-price estimate. When a run has token counts and its default model was unreported, the estimate can use the agent's fallback rate. The metric picker also includes measured outcomes available for the selection. Performance metrics require a successful implementation and a recorded measurement. Each point shows the number of contributing runs as `n`. An adjusted point also shows how many measured runs were available when that differs from the contributing count.

For each runtime metric, comparison statistics average available track values within a successful performance measurement, then average the successful measurements for that generated run. Default, non-default, and unrecorded harness settings get equal weight. Repeating the performance measurement increases the evidence for that run while its weight among generated runs stays the same. Legacy run metrics supply one measurement where there is no measurement history.

The heatmap opens in **Raw averages**. Use **Heatmap values** to switch to baseline-adjusted values. **Bar values** controls the bar charts independently.

Edit `heatmapAxisPriority` in [analysisConfig.ts](../frontend/src/comparison/analysisConfig.ts) to change the default order, then rebuild the dashboard frontend. The default priority starts with skill, MCP, language, model, and task. Fixed and unrecorded parameters do not take a slot.

Use **Analysis setup** in **Design comparison** to choose variables of interest or change pooling. Automatic selection uses the varying inputs from the coverage plan. When the plan supplies no varying input, it uses the usual benchmark inputs that vary among linked runs. JDK and CLI versions have separate automatic pooling controls. To pool specific recorded versions, open the relevant version section and select the members. An explicit pool takes precedence for its members. Pooling treats those versions as one level for Overview groups and matching, so changes associated with those versions cannot be measured separately in that analysis. Launch settings, run metadata, and coverage matching retain the recorded versions.

## Baseline-adjusted values

For a bar chart, group runs by the displayed input and match the groups on all the other varying inputs. Keep the matching sets with measurements for every displayed level that has data. Matching sets require a recorded value for each applicable matching parameter. Compute the mean within each level of each shared set. Replicates improve that mean, and each set gets one vote.

For a positive ratio metric such as tokens, time, or cost, divide each level mean by its baseline mean **within the same set**. Take the equal-weight geometric mean of those ratios and convert it to percentage change.

```text
change_percent = 100 × (exp(mean(log(level_mean / baseline_mean))) − 1)
```

For example, the first task uses 10 tokens from Gemini and 1 from Codex. The third uses 20 and 1. Its ratios against the first task are 2 and 1, so the baseline-adjusted change is about **+41.4%**. The second task, at 12 and 2 tokens, is about **+54.9%** by the same calculation. This gives each agent equal weight in the task comparison.

The center line is zero change relative to the selected baseline. Its label gives the absolute measurement of that baseline across the matched sets, using a geometric mean for ratios and an arithmetic mean for differences. A blue dot marks an exact zero change.

For pass rates, average the within-set differences and report percentage points. Sets with zero or negative values cannot establish a geometric ratio. When a chart has no matched measurements, it displays explicitly labeled raw averages and their sample sizes. If some heatmap columns have matched measurements, cells without a supported estimate display a dash.

The original detailed analysis uses [its configured weighting and common-support settings](ARCHITECTURE.md#11-analytics-architecture). The exploratory charts described here use equal weight per matched set. The architecture also covers [visualizations](ARCHITECTURE.md#12-analytics-visualizations) and [future federation](ARCHITECTURE.md#13-future-federation-requirements).
