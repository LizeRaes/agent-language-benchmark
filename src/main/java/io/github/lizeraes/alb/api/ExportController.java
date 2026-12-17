package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.experiment.ExperimentLabel;
import io.github.lizeraes.alb.experiment.ExperimentParameters;
import io.github.lizeraes.alb.experiment.RunViews;
import io.github.lizeraes.alb.security.SecretRedactor;
import io.github.lizeraes.alb.persistence.RunRepository;
import io.github.lizeraes.alb.experiment.ComparisonBuilderService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/export")
public class ExportController {

    private final RunRepository repository;
    private final ComparisonBuilderService builder;
    private final JsonMapper jsonMapper;
    private final AlbProperties properties;

    public ExportController(RunRepository repository, JsonMapper jsonMapper, AlbProperties properties, ComparisonBuilderService builder) {
        this.repository = repository;
        this.builder = builder;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
    }

    @GetMapping
    public ResponseEntity<byte[]> export(
            @RequestParam(defaultValue = "json") String format,
            @RequestParam(required = false) String experimentId,
            @RequestParam(required = false) String comparisonId,
            @RequestParam(required = false) String taskId,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String agent
    ) throws Exception {
        List<Map<String, Object>> runs = builder.primaryEvidence(comparisonId,
                repository.listRuns(experimentId, taskId, language, agent, null, null, false, comparisonId, true));
        List<Map<String, Object>> payload = new ArrayList<>();
        for (Map<String, Object> run : runs) {
            Map<String, Object> row = new LinkedHashMap<>(run);
            row.put("run_label", ExperimentLabel.runLabel(
                    run.get("batch_number"),
                    run.get("batch_run_number"),
                    run.get("run_number"),
                    String.valueOf(run.get("id"))
            ));
            String runId = String.valueOf(run.get("id"));
            Map<String, Object> configuration = RunViews.configuration(run, jsonMapper);
            row.put("runSchemaVersion", configuration.get("schemaVersion"));
            row.put("inputParameters", RunViews.inputParameters(configuration));
            row.put("executionProvenance", RunViews.provenance(run, configuration, jsonMapper));
            row.put("metrics", repository.metricsFor(runId));
            row.put("artifactReferences", RunViews.artifacts(repository.artifactsFor(runId)));
            if (experimentId != null) {
                row.put("reused", !experimentId.equals(run.get("experiment_id")));
            }
            payload.add(row);
        }
        if ("csv".equalsIgnoreCase(format)) {
            String csv = toCsv(payload);
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"alb-results.csv\"")
                    .contentType(MediaType.parseMediaType("text/csv"))
                    .body(csv.getBytes(StandardCharsets.UTF_8));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("attribution", properties.getAttribution());
        body.put("version", properties.getVersion());
        body.put("experimentId", experimentId);
        body.put("sampleSize", payload.size());
        body.put("runs", payload);
        byte[] json = SecretRedactor.redact(jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(body)).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"alb-results.json\"")
                .contentType(MediaType.APPLICATION_JSON)
                .body(json);
    }

    private String toCsv(List<Map<String, Object>> rows) {
        List<String> headers = new ArrayList<>(List.of(
                "run_label", "batch_number", "batch_run_number", "run_number", "id", "experiment_id", "task_id", "category", "language", "agent", "model", "tooling_profile",
                "attempt_number", "status", "success", "tests_passed", "tests_failed", "tests_total", "reused"
        ));
        List<String> parameterIds = ExperimentParameters.DEFINITIONS.stream().filter(ExperimentParameters.Definition::supported)
                .map(ExperimentParameters.Definition::id).toList();
        parameterIds.forEach(id -> headers.add("parameter." + id));
        for (Map<String, Object> row : rows) {
            var parameters = (Map<?, ?>) row.get("inputParameters");
            parameterIds.forEach(id -> row.put("parameter." + id, parameters.get(id)));
            for (Object value : (List<?>) row.get("metrics")) {
                var metric = (Map<?, ?>) value;
                String header = "metric." + metric.get("name");
                if (!headers.contains(header)) {
                    headers.add(header);
                }
                row.put(header, metric.get("value"));
            }
        }
        StringBuilder csv = new StringBuilder();
        csv.append("# ").append(properties.getAttribution()).append('\n');
        csv.append("# version=").append(properties.getVersion()).append(" sampleSize=").append(rows.size()).append('\n');
        csv.append(String.join(",", headers)).append('\n');
        for (Map<String, Object> row : rows) {
            csv.append(headers.stream()
                    .map(header -> csvCell(row.get(header)))
                    .collect(Collectors.joining(",")));
            csv.append('\n');
        }
        return csv.toString();
    }

    private String csvCell(Object value) {
        if (value == null) {
            return "";
        }
        String text = SecretRedactor.redact(value instanceof Map<?, ?> ? jsonMapper.writeValueAsString(value) : String.valueOf(value));
        if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
