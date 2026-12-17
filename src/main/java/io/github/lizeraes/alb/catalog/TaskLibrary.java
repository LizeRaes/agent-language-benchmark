package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.domain.LanguageId;
import io.github.lizeraes.alb.domain.TaskCategory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

@Component
public class TaskLibrary {

    private static final int MAX_FILE_BYTES = 1_000_000;
    private static final List<String> SKIP_DIR_NAMES = List.of(".git", "node_modules", "target", "__pycache__");

    private final TaskCatalog catalog;
    private final JsonMapper jsonMapper;

    public TaskLibrary(TaskCatalog catalog, JsonMapper jsonMapper) {
        this.catalog = catalog;
        this.jsonMapper = jsonMapper;
    }

    public List<Map<String, Object>> catalogSummaries() {
        return catalog.all().stream().map(this::summary).toList();
    }

    public Map<String, Object> detail(String id) {
        TaskDefinition task = catalog.require(id);
        Map<String, Object> body = summary(task);
        body.put("specification", task.specification());
        body.put("prompt", task.prompt());
        body.put("directory", task.directory().toString());
        body.put("promptFile", "prompt.md");
        body.put("specFile", "spec.md");
        Map<String, Object> languages = new LinkedHashMap<>();
        task.languages().forEach((language, spec) -> languages.put(language.id(), languageBody(language, spec)));
        body.put("languageSpecs", languages);
        body.put("tree", tree(task));
        return body;
    }

    public Map<String, Object> summary(TaskDefinition task) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", task.id());
        body.put("family", task.family());
        body.put("version", task.version());
        body.put("category", task.category().id());
        body.put("categoryLabel", task.category().displayName());
        body.put("title", task.title());
        body.put("summary", task.summary());
        body.put("evaluatorVersion", task.evaluatorVersion());
        body.put("languages", task.languages().keySet().stream().map(LanguageId::id).toList());
        var performanceLanguages = task.languages().entrySet().stream()
                .filter(entry -> entry.getValue().performanceCommand() != null)
                .map(entry -> entry.getKey().id()).toList();
        body.put("hasPerformance", !performanceLanguages.isEmpty());
        body.put("performanceLanguages", performanceLanguages);
        TaskPerformanceSpec performance = task.performance();
        body.put("performance", Map.of(
                "kind", performance.kind(),
                "warmupIterations", performance.warmupIterations(),
                "measuredIterations", performance.measuredIterations(),
                "maxConcurrency", performance.maxConcurrency()
        ));
        return body;
    }

    public Map<String, Object> readFile(String taskId, String relative) throws IOException {
        TaskDefinition task = catalog.require(taskId);
        Path path = resolve(task, relative);
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("File not found: " + relative);
        }
        long size = Files.size(path);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("path", relativePath(task, path));
        body.put("name", path.getFileName().toString());
        body.put("size", size);
        if (size > MAX_FILE_BYTES) {
            body.put("binary", true);
            body.put("content", "");
            body.put("note", "File is larger than 1 MB and was not opened.");
            return body;
        }
        byte[] bytes = Files.readAllBytes(path);
        if (isBinary(bytes)) {
            body.put("binary", true);
            body.put("content", "");
            body.put("note", "Binary file.");
            return body;
        }
        body.put("binary", false);
        body.put("content", new String(bytes, StandardCharsets.UTF_8));
        return body;
    }

    public Map<String, Object> writeFile(String taskId, String relative, String content) throws IOException {
        TaskDefinition task = catalog.require(taskId);
        Path path = resolve(task, relative);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content == null ? "" : content);
        maybeReload(relative);
        return readFile(taskId, relativePath(catalog.require(taskId), path));
    }

    public Map<String, Object> create(CreateTaskRequest request) throws IOException {
        String id = normalizeId(request.id());
        if (catalog.find(id).isPresent()) {
            throw new IllegalArgumentException("Task already exists: " + id);
        }
        String cloneFrom = request.cloneFrom() == null ? "" : request.cloneFrom().trim();
        if (cloneFrom.isBlank()) {
            throw new IllegalArgumentException("Clone from an existing task so the language trees and tests come along.");
        }
        TaskDefinition source = catalog.require(cloneFrom);
        Path destination = catalog.tasksDir().resolve(id);
        if (Files.exists(destination)) {
            throw new IllegalArgumentException("Directory already exists: " + destination);
        }
        copyTree(source.directory(), destination);
        Path taskJson = destination.resolve("task.json");
        Map<String, Object> json = readMap(taskJson);
        json.put("id", id);
        json.put("family", blankTo(request.family(), id));
        json.put("title", blankTo(request.title(), id));
        json.put("summary", request.summary() == null ? "" : request.summary().trim());
        json.put("version", blankTo(request.version(), "1.0.0"));
        if (request.category() != null && !request.category().isBlank()) {
            json.put("category", TaskCategory.fromId(request.category()).id());
        }
        Files.writeString(taskJson, jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(json));
        addToCatalogIndex(id);
        catalog.reload();
        return detail(id);
    }

    private void addToCatalogIndex(String id) throws IOException {
        Path catalogFile = catalog.tasksDir().resolve("catalog.json");
        Map<String, Object> index;
        if (Files.isRegularFile(catalogFile)) {
            index = readMap(catalogFile);
        } else {
            index = new LinkedHashMap<>();
            index.put("version", "0.1.0");
            index.put("tasks", new ArrayList<String>());
        }
        Object raw = index.get("tasks");
        List<String> ids = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    ids.add(String.valueOf(item));
                }
            }
        }
        if (!ids.contains(id)) {
            ids.add(id);
        }
        index.put("tasks", ids);
        Files.writeString(catalogFile, jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(index));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> readMap(Path file) throws IOException {
        Object parsed = jsonMapper.readValue(Files.readString(file), Map.class);
        if (parsed instanceof Map<?, ?> map) {
            return new LinkedHashMap<>((Map<String, Object>) map);
        }
        throw new IllegalStateException("Expected JSON object in " + file);
    }

    private void maybeReload(String relative) {
        String name = Path.of(relative).getFileName().toString();
        if ("task.json".equals(name) || "prompt.md".equals(name) || "spec.md".equals(name) || "catalog.json".equals(name)) {
            catalog.reload();
        }
    }

    private Map<String, Object> languageBody(LanguageId language, LanguageTaskSpec spec) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", language.id());
        body.put("label", language.displayName());
        body.put("setupCommand", spec.setupCommand());
        body.put("buildCommand", spec.buildCommand());
        body.put("testCommand", spec.testCommand());
        body.put("performanceCommand", spec.performanceCommand());
        body.put("sourceRoots", spec.sourceRoots());
        body.put("visibleTestGlobs", spec.visibleTestGlobs());
        body.put("hiddenTests", spec.hiddenTests());
        body.put("env", spec.env());
        return body;
    }

    private List<Map<String, Object>> tree(TaskDefinition task) {
        Path root = task.directory();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = walk
                    .filter(Files::isRegularFile)
                    .filter(path -> !shouldSkip(root.relativize(path)))
                    .sorted(Comparator.comparing(path -> relativePath(task, path)))
                    .toList();
            List<Map<String, Object>> nodes = new ArrayList<>();
            for (Path path : files) {
                Map<String, Object> node = new LinkedHashMap<>();
                node.put("path", relativePath(task, path));
                node.put("name", path.getFileName().toString());
                node.put("size", Files.size(path));
                nodes.add(node);
            }
            return nodes;
        } catch (IOException e) {
            throw new IllegalStateException("Could not list files for " + task.id(), e);
        }
    }

    private boolean shouldSkip(Path relative) {
        for (Path part : relative) {
            String name = part.toString();
            if (SKIP_DIR_NAMES.contains(name) || name.equals(".DS_Store")) {
                return true;
            }
        }
        return false;
    }

    private Path resolve(TaskDefinition task, String relative) {
        if (relative == null || relative.isBlank()) {
            throw new IllegalArgumentException("File path is required");
        }
        String cleaned = relative.replace('\\', '/');
        if (cleaned.startsWith("/") || cleaned.contains(":")) {
            throw new IllegalArgumentException("Path must be relative to the task directory");
        }
        Path root = task.directory().toAbsolutePath().normalize();
        Path resolved = root.resolve(cleaned).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("Path is outside the task directory");
        }
        return resolved;
    }

    private String relativePath(TaskDefinition task, Path path) {
        return task.directory().toAbsolutePath().normalize().relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    private void copyTree(Path source, Path destination) throws IOException {
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path path : walk.toList()) {
                Path target = destination.resolve(source.relativize(path).toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private boolean isBinary(byte[] bytes) {
        int inspect = Math.min(bytes.length, 8000);
        for (int i = 0; i < inspect; i++) {
            if (bytes[i] == 0) {
                return true;
            }
        }
        return false;
    }

    private String normalizeId(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Task id is required");
        }
        String id = raw.trim().toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) {
            throw new IllegalArgumentException("Task id must be lowercase letters, digits, and hyphens");
        }
        return id;
    }

    private String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    public record CreateTaskRequest(
            String id,
            String title,
            String summary,
            String family,
            String category,
            String version,
            String cloneFrom
    ) {
    }
}
