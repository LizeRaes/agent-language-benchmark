# TODO

- [ ] Recover the original `docs/goal-architecture.png` and embed it in [Architecture](docs/ARCHITECTURE.md).
- [x] Add the parameter registry, versioned run configuration and immutable execution settings.
- [x] Rehearse historical migration and apply it to the restored database. Verify run IDs, relationships, metrics and measurement context.
- [x] Allow new experiments to include existing runs by ID alongside new attempts. Show where reused results came from and what context is missing.
- [x] Sanitize existing data and future persisted output. Verify the shareable `data/` tree and keep raw execution files private.
- [x] Update batch setup with compatible parameter selection, a shared planning preview and historical run selection.
- [x] Separate Launch batch from Design experiment. Add editable evidence selection, coverage counts, and targeted follow-up batches.
- [ ] Add [Git skill import](skills/README.md#proposed-git-import) with automatic commit pinning, a private cache and per-run provenance.
- [ ] Review Stages A and B in the frozen local test copy.
- [x] Add configuration counts, matching-run suggestions, and exploratory charts to Comparison Overview. Document [comparison statistics](docs/COMPARISON_STATISTICS.md).
- [ ] Add timeout-aware comparison results with explicit handling and reporting for attempts and batches that hit a time limit.
- [ ] Continue [Stage C — Analytics](docs/ARCHITECTURE.md#stage-c--analytics) after that review. The detailed plan covers the [experiment context](docs/ARCHITECTURE.md#10-reusable-experimental-context-component), [analysis and filtering](docs/ARCHITECTURE.md#11-analytics-architecture), and [heatmaps, grouped bars, and tables](docs/ARCHITECTURE.md#12-analytics-visualizations).
- [ ] Implement [Stage D — MCP integration](docs/ARCHITECTURE.md#stage-d--mcp-integration-subsequent-work). Record MCP configuration per run and keep it isolated from global agent settings. [Parameter bundles](docs/ARCHITECTURE.md#4-parameter-configurations-and-bundles) describe how MCP configurations fit the experiment model.
- [ ] Extract and verify MCP calls and skill activity from agents other than Codex. Their current traces do not have validated coverage.

The [implementation sequence](docs/ARCHITECTURE.md#14-implementation-sequence) and [acceptance criteria](docs/ARCHITECTURE.md#15-testing-and-acceptance-criteria) define the review checkpoint.
