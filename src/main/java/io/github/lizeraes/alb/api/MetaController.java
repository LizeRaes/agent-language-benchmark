package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.analysis.SpendEstimator;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.AgentId;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.TaskCategory;
import io.github.lizeraes.alb.domain.ToolingProfile;
import io.github.lizeraes.alb.eval.perf.DocumentedRuntimes;
import io.github.lizeraes.alb.persistence.DatabaseBackupService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class MetaController {

    private final AlbProperties properties;
    private final DatabaseBackupService backups;
    private final SpendEstimator spend;

    public MetaController(AlbProperties properties, DatabaseBackupService backups, SpendEstimator spend) {
        this.properties = properties;
        this.backups = backups;
        this.spend = spend;
    }

    @GetMapping("/spend/today")
    public Map<String, Object> spendToday() {
        ZoneId zone = ZoneId.systemDefault();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("day", LocalDate.now(zone).toString());
        body.put("timeZone", zone.getId());
        SpendEstimator.attach(body, spend.forToday());
        return body;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("name", "Agentic Language Benchmark");
        body.put("version", properties.getVersion());
        body.put("attribution", properties.getAttribution());
        body.put("dataDir", properties.getDataDir().toAbsolutePath().toString());
        body.put("database", properties.databaseFile().toAbsolutePath().toString());
        body.put("backup", backups.status());
        return body;
    }

    @GetMapping("/meta")
    public Map<String, Object> meta() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", properties.getVersion());
        body.put("attribution", properties.getAttribution());
        body.put("agents", Arrays.stream(AgentId.values()).map(agent -> Map.of(
                "id", agent.id(),
                "name", agent.displayName()
        )).toList());
        body.put("languages", Arrays.stream(LanguageId.values()).map(language -> Map.of(
                "id", language.id(),
                "name", language.displayName()
        )).toList());
        body.put("categories", Arrays.stream(TaskCategory.values()).map(category -> Map.of(
                "id", category.id(),
                "name", category.displayName()
        )).toList());
        body.put("toolingProfiles", Arrays.stream(ToolingProfile.values()).map(profile -> Map.of(
                "id", profile.id(),
                "description", profile.description()
        )).toList());
        body.put("performanceTracks", List.of(
                Map.of("id", "out_of_the_box", "label", "Out of the box", "question", "What does a customer get today?"),
                Map.of("id", "optimized_runtime", "label", "Optimized runtime", "question", "What can each ecosystem deliver?"),
                Map.of("id", "agent_optimized", "label", "Agent optimized", "question", "How well does the agent understand the ecosystem?")
        ));
        body.put("documentedRuntimes", DocumentedRuntimes.catalog());
        return body;
    }
}
