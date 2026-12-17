package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.catalog.SkillCatalog;
import io.github.lizeraes.alb.catalog.GitSkillImport;
import io.github.lizeraes.alb.domain.LanguageId;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/skills")
public class SkillController {

    private final SkillCatalog skills;

    private final GitSkillImport git;

    public SkillController(SkillCatalog skills, GitSkillImport git) {
        this.skills = skills;
        this.git = git;
    }

    public record Import(String language, String repository, String ref, String skillPath, String rulesPath, String name) {}
    public record Rename(String name) {}

    @PostMapping("/git")
    public Map<String, Object> importSkill(@RequestBody Import request) {
        var skill = git.importSkill(LanguageId.fromId(request.language()), request.repository(), request.ref(), request.skillPath(), request.rulesPath());
        if (request.name() != null && !request.name().isBlank()) skills.rename(skill, request.name());
        return skills.describe(skill, true);
    }

    @PostMapping("/git/{language}/{id}/refresh")
    public Map<String, Object> refresh(@PathVariable String language, @PathVariable String id) {
        return skills.describe(git.refresh(LanguageId.fromId(language), id), true);
    }

    @PostMapping("/git/{language}/{id}/test")
    public Map<String, String> test(@PathVariable String language, @PathVariable String id) {
        return Map.of("commit", git.testFetch(LanguageId.fromId(language), id));
    }

    @GetMapping
    public Map<String, Object> list() {
        return skills.snapshot();
    }

    @GetMapping("/setup")
    public Map<String, Object> setup() {
        return skills.snapshot(true);
    }

    @PutMapping("/{language}/{id}/name")
    public Map<String, Object> rename(@PathVariable String language, @PathVariable String id, @RequestBody Rename request) {
        var skill = skills.require(LanguageId.fromId(language), id);
        skills.rename(skill, request.name());
        return skills.describe(skill, true);
    }

    @DeleteMapping("/git/{language}/{id}")
    public Map<String, Boolean> remove(@PathVariable String language, @PathVariable String id) {
        git.remove(LanguageId.fromId(language), id);
        return Map.of("removed", true);
    }
}
