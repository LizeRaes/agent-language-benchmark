package io.github.lizeraes.alb.catalog;

import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.LanguageId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkillCatalogTest {

    @TempDir
    Path temp;

    @Test
    void discoversMarkdownAndSkipsInvalidNames() throws Exception {
        Path java = temp.resolve("java");
        Files.createDirectories(java);
        Files.writeString(java.resolve("virtual-threads.md"), """
                ---
                name: Virtual threads
                description: Prefer virtual threads for blocking I/O.
                ---
                Body
                """);
        Files.writeString(java.resolve("Not Valid.md"), "ignored");
        Files.writeString(java.resolve("README.md"), "ignored");
        AlbProperties properties = new AlbProperties();
        properties.setSkillsDir(temp);
        SkillCatalog catalog = new SkillCatalog(properties);
        List<LanguageSkill> skills = catalog.forLanguage(LanguageId.JAVA);
        assertEquals(1, skills.size());
        assertEquals("virtual-threads", skills.get(0).id());
        assertEquals("Virtual threads", skills.get(0).name());
        assertTrue(catalog.forLanguage(LanguageId.PYTHON).isEmpty());
    }
}
