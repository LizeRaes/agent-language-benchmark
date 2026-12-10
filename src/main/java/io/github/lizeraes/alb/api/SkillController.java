package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.catalog.SkillCatalog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/skills")
public class SkillController {

    private final SkillCatalog skills;

    public SkillController(SkillCatalog skills) {
        this.skills = skills;
    }

    @GetMapping
    public Map<String, Object> list() {
        return skills.snapshot();
    }
}
