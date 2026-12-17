package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.api.dto.PerformanceStartRequest;
import io.github.lizeraes.alb.eval.perf.PerformanceMeasureService;
import io.github.lizeraes.alb.experiment.PerformanceSettings;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/performance")
public class PerformanceController {

    private final PerformanceMeasureService performance;

    public PerformanceController(PerformanceMeasureService performance) {
        this.performance = performance;
    }

    @GetMapping
    public Map<String, Object> snapshot(
            @RequestParam(required = false) String runId,
            @RequestParam(required = false) List<String> batchId,
            @RequestParam(required = false) String comparisonId,
            @RequestParam(required = false) List<String> runIds
    ) {
        return performance.snapshot(resolve(runId, batchId, comparisonId, runIds));
    }

    @PostMapping
    public Map<String, Object> start(@RequestBody(required = false) PerformanceStartRequest body) {
        PerformanceStartRequest request = body == null
                ? new PerformanceStartRequest(null, null, null, List.of(), List.of(), PerformanceSettings.defaults(), null)
                : body;
        List<String> batchIds = new ArrayList<>();
        if (request.batchId() != null && !request.batchId().isBlank()) {
            batchIds.add(request.batchId());
        }
        if (request.batchIds() != null) {
            batchIds.addAll(request.batchIds());
        }
        List<String> ids = resolve(request.runId(), batchIds, request.comparisonId(), request.runIds());
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("Select a run, batch, or comparison with stored code.");
        }
        return performance.start(ids, request.performance(), request.targetMeasurements());
    }

    @GetMapping("/jobs/{id}")
    public Map<String, Object> job(@PathVariable String id) {
        return performance.job(id);
    }

    private List<String> resolve(String runId, List<String> batchIds, String comparisonId, List<String> runIds) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (runIds != null) {
            for (String id : runIds) {
                if (id != null && !id.isBlank()) {
                    ids.add(id);
                }
            }
        }
        if (batchIds == null || batchIds.isEmpty()) {
            ids.addAll(performance.expand(runId, null, comparisonId));
        } else {
            for (String batchId : batchIds) {
                ids.addAll(performance.expand(runId, batchId, comparisonId));
                runId = null;
                comparisonId = null;
            }
        }
        return new ArrayList<>(ids);
    }
}
