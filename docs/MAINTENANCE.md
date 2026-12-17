# Maintenance

Check published API prices daily to keep [cost estimates](COST_ESTIMATES.md) current. Check available agent models daily when practical and at least once a week.

1. In **Agents**, use **Refresh models** for each installed agent. Check the vendor's model list for additions, retired IDs, and changes to defaults or aliases. Verify changed selections with **Live test** before using them in a benchmark. [OpenAI](https://developers.openai.com/api/docs/models), [Anthropic](https://platform.claude.com/docs/en/about-claude/models/overview), [Google](https://ai.google.dev/gemini-api/docs/models), [Cursor](https://cursor.com/docs/models-and-pricing).
2. Verify published API rates for input, output, cached input, cache writes, and reasoning where applicable. Check the rate tiers and each agent's fallback pricing model. Update [ModelPriceBook.java](../src/main/java/io/github/lizeraes/alb/analysis/ModelPriceBook.java) when rates or mappings change. Record the new table version and verification date, and run the pricing tests. Keep provider-reported spend and previously recorded price-table provenance. [OpenAI pricing](https://developers.openai.com/api/docs/pricing), [Anthropic pricing](https://platform.claude.com/docs/en/about-claude/pricing), [Gemini pricing](https://ai.google.dev/gemini-api/docs/pricing), [Cursor pricing](https://cursor.com/docs/models-and-pricing).

## Model identity across runs

The run stores the requested model in `model` and an identifier extracted from CLI events in `model_snapshot` when available. Run details show the reported identifier first. For a default or auto selection with no captured identifier, they show **Model unreported**. An estimated cost may still use the price book's fallback rate.

For comparisons over time, choose a specific versioned model ID where the CLI supports one and verify the runtime identifier in a sample run. When reusing older runs, check their snapshots before treating them as observations of the same model. Default selections and aliases can change between runs, and a reported alias alone may leave the exact revision unknown.
