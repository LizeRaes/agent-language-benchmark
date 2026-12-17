package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.api.dto.ExperimentRequestDto;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.experiment.ExperimentDesignService;
import io.github.lizeraes.alb.experiment.ExperimentService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/designs")
public class ExperimentDesignController {

    private final ExperimentDesignService designs;
    private final ExperimentService experiments;
    private final AlbProperties properties;

    public ExperimentDesignController(ExperimentDesignService designs, ExperimentService experiments, AlbProperties properties) {
        this.designs = designs;
        this.experiments = experiments;
        this.properties = properties;
    }

    public record Draft(String name, String description, String researchQuestion, String hypothesis, String mode,
                        Boolean finishedOnly, Boolean includeUnverified, List<String> runIds, List<String> batchIds,
                        ExperimentRequestDto matrix) {}

    public record Launch(Map<String, Integer> quantities, Boolean fillMissing) {}

    @GetMapping
    public List<Map<String, Object>> list() {
        return experiments.listComparisons();
    }

    @GetMapping("/{id}")
    public ExperimentDesignService.Design one(@PathVariable String id) {
        return designs.load(id);
    }

    @PostMapping("/coverage")
    public ExperimentDesignService.Coverage coverage(@RequestBody ExperimentRequestDto matrix) {
        return designs.coverage(ExperimentController.toRequest(matrix, properties));
    }

    @PostMapping
    public ExperimentDesignService.Design create(@RequestBody Draft draft) {
        return designs.save(null, selection(draft));
    }

    @PutMapping("/{id}")
    public ExperimentDesignService.Design edit(@PathVariable String id, @RequestBody Draft draft) {
        return designs.save(id, selection(draft));
    }

    @PostMapping("/{id}/launch")
    public Map<String, String> launch(@PathVariable String id, @RequestBody Launch request) {
        return Map.of("batchId", designs.launch(id, request.quantities(), Boolean.TRUE.equals(request.fillMissing())));
    }

    private ExperimentDesignService.Selection selection(Draft draft) {
        return new ExperimentDesignService.Selection(draft.name(), draft.description(), draft.researchQuestion(),
                draft.hypothesis(), draft.mode(), !Boolean.FALSE.equals(draft.finishedOnly()),
                Boolean.TRUE.equals(draft.includeUnverified()), draft.runIds(), draft.batchIds(), List.of(),
                draft.matrix() == null ? null : ExperimentController.toRequest(draft.matrix(), properties));
    }
}
