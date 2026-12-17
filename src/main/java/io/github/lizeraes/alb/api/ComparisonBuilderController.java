package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.api.dto.ExperimentRequestDto;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.experiment.ComparisonBuilderService;
import io.github.lizeraes.alb.experiment.ComparisonBuilderService.*;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/comparison-builder")
public class ComparisonBuilderController {
    private final ComparisonBuilderService builder;
    private final AlbProperties properties;

    public ComparisonBuilderController(ComparisonBuilderService builder, AlbProperties properties) {
        this.builder = builder;
        this.properties = properties;
    }

    public record PlanPreview(ExperimentRequestDto matrix, List<String> taskTypes) {}
    public record Save(Draft draft, boolean replacePlan) {}
    public record Batch(Draft draft, boolean finishedOnly) {}
    public record Confirm(Options options, String token, String requestId) {}

    @GetMapping("/{id}")
    public Saved load(@PathVariable String id) {
        return builder.load(id);
    }

    @PostMapping("/plan")
    public Plan plan(@RequestBody PlanPreview request) {
        return builder.preview(ExperimentController.toRequest(request.matrix(), properties), request.taskTypes());
    }

    @PostMapping("/coverage")
    public Coverage coverage(@RequestBody Draft draft) {
        return builder.coverage(draft);
    }

    @PostMapping("/batches/{id}")
    public BatchPreview batch(@PathVariable String id, @RequestBody Batch request) {
        return builder.batch(id, request.draft(), request.finishedOnly());
    }

    @PostMapping
    public Saved create(@RequestBody Save request) {
        return builder.save(null, request.draft(), request.replacePlan());
    }

    @PutMapping("/{id}")
    public Saved save(@PathVariable String id, @RequestBody Save request) {
        return builder.save(id, request.draft(), request.replacePlan());
    }

    @PostMapping("/{id}/review")
    public Review review(@PathVariable String id, @RequestBody Options options) {
        return builder.review(id, options);
    }

    @PostMapping("/{id}/confirm")
    public Confirmation confirm(@PathVariable String id, @RequestBody Confirm request) {
        return builder.confirm(id, request.options(), request.token(), request.requestId());
    }
}
