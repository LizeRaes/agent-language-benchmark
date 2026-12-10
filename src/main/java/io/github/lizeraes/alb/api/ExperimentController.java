package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.api.dto.ExperimentRequestDto;
import io.github.lizeraes.alb.api.dto.RunGroupRequest;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.experiment.ExperimentRequest;
import io.github.lizeraes.alb.experiment.ExperimentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/experiments")
public class ExperimentController {

    private final ExperimentService experiments;
    private final AlbProperties properties;

    public ExperimentController(ExperimentService experiments, AlbProperties properties) {
        this.experiments = experiments;
        this.properties = properties;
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

    @PostMapping("/plan")
    public Map<String, Object> plan(@RequestBody ExperimentRequestDto dto) {
        return experiments.preview(toRequest(dto));
    }

    @PostMapping("/run")
    public Map<String, Object> run(@RequestBody ExperimentRequestDto dto) {
        String id = experiments.start(toRequest(dto), dto.description());
        return Map.of(
                "experimentId", id,
                "batchId", id,
                "comparisonId", id,
                "status", "running",
                "name", experiments.get(id).get("name")
        );
    }

    @PostMapping("/{id}/stop")
    public Map<String, Object> stop(@PathVariable String id) {
        experiments.stop(id);
        return Map.of("experimentId", id, "status", "stop_requested");
    }

    @PostMapping("/{id}/pause")
    public Map<String, Object> pause(@PathVariable String id) {
        return experiments.pause(id);
    }

    @PostMapping("/{id}/resume")
    public Map<String, Object> resume(@PathVariable String id) {
        return experiments.resume(id);
    }

    @PostMapping("/pause")
    public Map<String, Object> pauseSelected(@RequestBody Map<String, List<String>> body) {
        return experiments.pauseMany(body == null ? List.of() : body.get("batchIds"));
    }

    @PostMapping("/resume")
    public Map<String, Object> resumeSelected(@RequestBody Map<String, List<String>> body) {
        return experiments.resumeMany(body == null ? List.of() : body.get("batchIds"));
    }

    @PostMapping("/stop")
    public Map<String, Object> stopAll() {
        experiments.stopAll();
        return Map.of("status", "stop_requested");
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        return experiments.list();
    }

    @GetMapping("/{id}")
    public Map<String, Object> one(@PathVariable String id) {
        return experiments.get(id);
    }

    private ExperimentRequest toRequest(ExperimentRequestDto dto) {
        Duration timeout = dto.timeout() == null || dto.timeout().isBlank()
                ? properties.getDefaultTimeout()
                : Duration.parse(dto.timeout());
        Duration batchTimeout = dto.batchTimeout() == null || dto.batchTimeout().isBlank()
                ? null
                : Duration.parse(dto.batchTimeout());
        return new ExperimentRequest(
                dto.taskIds(),
                dto.languages(),
                dto.agents(),
                dto.models(),
                dto.toolingProfiles(),
                dto.repetitions() == null ? 1 : dto.repetitions(),
                dto.concurrency() == null ? 1 : dto.concurrency(),
                timeout,
                dto.costBudgetUsd(),
                Boolean.TRUE.equals(dto.runAll()),
                dto.name(),
                dto.performance(),
                batchTimeout,
                dto.languageSkills()
        );
    }
}
