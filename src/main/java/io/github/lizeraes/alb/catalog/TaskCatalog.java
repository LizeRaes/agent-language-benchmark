package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.TaskCategory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class TaskCatalog {

    private static final Logger log = LoggerFactory.getLogger(TaskCatalog.class);

    private final Path tasksDir;
    private final JsonMapper jsonMapper;
    private final Map<String, TaskDefinition> tasks = new LinkedHashMap<>();

    public TaskCatalog(AlbProperties properties, JsonMapper jsonMapper) {
        this.tasksDir = properties.getTasksDir();
        this.jsonMapper = jsonMapper;
        reload();
    }

    public synchronized void reload() {
        tasks.clear();
        if (!Files.isDirectory(tasksDir)) {
            log.warn("Task directory {} does not exist yet", tasksDir.toAbsolutePath());
            return;
        }
        try {
            load(tasksDir, jsonMapper);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load task catalog from " + tasksDir, e);
        }
        log.info("Loaded {} benchmark tasks from {}", tasks.size(), tasksDir.toAbsolutePath());
    }

    public Path tasksDir() {
        return tasksDir;
    }

    public List<TaskDefinition> all() {
        return List.copyOf(tasks.values());
    }

    public Optional<TaskDefinition> find(String id) {
        return Optional.ofNullable(tasks.get(id));
    }

    public TaskDefinition require(String id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException("Unknown task: " + id));
    }

    private void load(Path tasksDir, JsonMapper jsonMapper) throws IOException {
        Path catalogFile = tasksDir.resolve("catalog.json");
        if (Files.isRegularFile(catalogFile)) {
            JsonNode root = jsonMapper.readTree(Files.readString(catalogFile));
            JsonNode taskIds = root.get("tasks");
            if (taskIds != null && taskIds.isArray()) {
                for (JsonNode node : taskIds) {
                    Path taskJson = tasksDir.resolve(node.asString()).resolve("task.json");
                    loadTask(taskJson, jsonMapper);
                }
                return;
            }
        }
        try (var stream = Files.walk(tasksDir, 3)) {
            stream.filter(path -> path.getFileName().toString().equals("task.json"))
                    .forEach(path -> loadTask(path, jsonMapper));
        }
    }

    private void loadTask(Path taskJson, JsonMapper jsonMapper) {
        if (!Files.isRegularFile(taskJson)) {
            log.warn("Skipping missing task file {}", taskJson);
            return;
        }
        try {
            JsonNode node = jsonMapper.readTree(Files.readString(taskJson));
            Path directory = taskJson.getParent();
            TaskDefinition task = parse(node, directory);
            tasks.put(task.id(), task);
        } catch (Exception e) {
            throw new IllegalStateException("Invalid task definition: " + taskJson, e);
        }
    }

    private TaskDefinition parse(JsonNode node, Path directory) throws IOException {
        String id = text(node, "id");
        String prompt = readOptionalFile(directory, node.path("promptFile").asString("prompt.md"));
        String spec = readOptionalFile(directory, node.path("specFile").asString("spec.md"));
        Map<LanguageId, LanguageTaskSpec> languages = new EnumMap<>(LanguageId.class);
        JsonNode languagesNode = node.path("languages");
        languagesNode.propertyNames().forEach(name -> {
            LanguageId language = LanguageId.fromId(name);
            languages.put(language, parseLanguage(languagesNode.get(name)));
        });
        return new TaskDefinition(
                id,
                text(node, "family"),
                node.path("version").asString("1.0.0"),
                TaskCategory.fromId(text(node, "category")),
                text(node, "title"),
                node.path("summary").asString(""),
                node.path("evaluatorVersion").asString("1"),
                directory,
                prompt,
                spec,
                languages,
                TaskPerformanceSpec.fromNode(id, node.get("performance"))
        );
    }

    private LanguageTaskSpec parseLanguage(JsonNode node) {
        List<LanguageTaskSpec.HiddenTestCopy> hidden = new ArrayList<>();
        JsonNode hiddenNode = node.path("hiddenTests");
        if (hiddenNode.isArray()) {
            for (JsonNode item : hiddenNode) {
                hidden.add(new LanguageTaskSpec.HiddenTestCopy(
                        item.path("from").asString(),
                        item.path("to").asString()
                ));
            }
        }
        Map<String, String> env = new LinkedHashMap<>();
        JsonNode envNode = node.path("env");
        envNode.propertyNames().forEach(key -> env.put(key, envNode.path(key).asString()));
        return new LanguageTaskSpec(
                emptyToNull(node.path("setupCommand").asString(null)),
                emptyToNull(node.path("buildCommand").asString(null)),
                node.path("testCommand").asString("true"),
                emptyToNull(node.path("performanceCommand").asString(null)),
                readStringList(node.path("visibleTestGlobs")),
                hidden,
                readStringList(node.path("sourceRoots")),
                env
        );
    }

    private List<String> readStringList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            values.add(item.asString());
        }
        return values;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.asString().isBlank()) {
            throw new IllegalArgumentException("Missing required field " + field);
        }
        return value.asString();
    }

    private String readOptionalFile(Path directory, String relative) throws IOException {
        if (relative == null || relative.isBlank()) {
            return "";
        }
        Path path = directory.resolve(relative);
        if (!Files.isRegularFile(path)) {
            return "";
        }
        return Files.readString(path);
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
