package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.analysis.comparison.ComparisonAnalysisService;
import io.github.lizeraes.alb.analysis.comparison.ComparisonQuery;
import io.github.lizeraes.alb.analysis.comparison.ComparisonOverview;
import io.github.lizeraes.alb.analysis.comparison.ComparisonReport;
import io.github.lizeraes.alb.api.dto.RunGroupRequest;
import io.github.lizeraes.alb.experiment.ExperimentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/comparisons")
public class ComparisonController {

    private final ExperimentService experiments;
    private final ComparisonAnalysisService analysis;
    private final ComparisonOverview overview;

    public ComparisonController(ExperimentService experiments, ComparisonAnalysisService analysis, ComparisonOverview overview) {
        this.experiments = experiments;
        this.analysis = analysis;
        this.overview = overview;
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody RunGroupRequest dto) {
        return experiments.createGroup(dto.name(), dto.description(), dto.runIds(), dto.batchIds());
    }

    @PostMapping("/{id}/rename")
    public Map<String, Object> rename(@PathVariable String id, @RequestBody RunGroupRequest dto) {
        return experiments.rename(id, dto.name(), dto.description());
    }

    @PostMapping("/{id}/runs")
    public Map<String, Object> addRuns(@PathVariable String id, @RequestBody RunGroupRequest dto) {
        return experiments.addRuns(id, dto.runIds(), dto.batchIds());
    }

    @PostMapping("/{id}/batches")
    public Map<String, Object> addBatches(@PathVariable String id, @RequestBody RunGroupRequest dto) {
        return experiments.addRuns(id, dto.runIds(), dto.batchIds());
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return experiments.listComparisons(includeArchived);
    }

    @PutMapping("/{id}/preferences")
    public Map<String, Object> preferences(@PathVariable String id, @RequestBody Preferences preferences) {
        return experiments.updateComparisonPreferences(id, preferences.favorite(), preferences.archived());
    }

    public record Preferences(Boolean favorite, Boolean archived) {}

    @GetMapping("/{id}")
    public Map<String, Object> one(@PathVariable String id) {
        return experiments.getComparison(id);
    }

    @GetMapping("/{id}/overview")
    public ComparisonOverview.Report overview(@PathVariable String id) {
        return overview.read(id);
    }

    @GetMapping("/analyze/catalog")
    public Map<String, Object> catalog() {
        return analysis.catalog();
    }

    @PostMapping("/{id}/analyze")
    public ComparisonReport analyze(@PathVariable String id, @RequestBody(required = false) ComparisonQuery query) {
        return analysis.analyze(id, query);
    }
}
