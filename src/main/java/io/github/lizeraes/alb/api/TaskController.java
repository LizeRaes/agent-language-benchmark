package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.analysis.SpendEstimator;
import io.github.lizeraes.alb.catalog.TaskLibrary;
import io.github.lizeraes.alb.catalog.TaskLibrary.CreateTaskRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final TaskLibrary library;
    private final SpendEstimator estimator;

    public TaskController(TaskLibrary library, SpendEstimator estimator) {
        this.library = library;
        this.estimator = estimator;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(defaultValue = "false") boolean includeExpectedTime) {
        var tasks = library.catalogSummaries();
        if (includeExpectedTime) {
            var estimates = estimator.taskTimes();
            tasks.forEach(task -> task.put("expectedTime", estimates.get(task.get("id"))));
        }
        return tasks;
    }

    @GetMapping("/{id}")
    public Map<String, Object> one(@PathVariable String id) {
        return library.detail(id);
    }

    @GetMapping("/{id}/file")
    public Map<String, Object> file(@PathVariable String id, @RequestParam String path) throws IOException {
        return library.readFile(id, path);
    }

    @PutMapping("/{id}/file")
    public Map<String, Object> writeFile(@PathVariable String id, @RequestBody FileWriteRequest body) throws IOException {
        if (body == null || body.path() == null || body.path().isBlank()) {
            throw new IllegalArgumentException("File path is required");
        }
        return library.writeFile(id, body.path(), body.content());
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody CreateTaskRequest request) throws IOException {
        if (request == null) {
            throw new IllegalArgumentException("Task body is required");
        }
        return library.create(request);
    }

    public record FileWriteRequest(String path, String content) {
    }
}
