package io.github.lizeraes.alb.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class HealthTest {

    static final Path TEMP;

    static {
        try {
            TEMP = Files.createTempDirectory("alb-health");
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("alb.data-dir", () -> TEMP.toString());
        registry.add("alb.tasks-dir", () -> "tasks");
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + TEMP.resolve("alb.sqlite"));
    }

    @Autowired
    MockMvc mvc;

    @Test
    void healthAndCatalogAreAvailable() throws Exception {
        mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.backup.dir").isString());
        mvc.perform(get("/api/tasks")).andExpect(status().isOk());
        mvc.perform(get("/api/agents/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].guide.installCommands").isArray())
                .andExpect(jsonPath("$[0].guide.envVars").isArray());
        mvc.perform(post("/api/agents/not-a-real-agent/test"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/live")).andExpect(status().isOk()).andExpect(jsonPath("$.runs").isArray());
        mvc.perform(get("/api/spend/today"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.day").isString())
                .andExpect(jsonPath("$.pricedRuns").isNumber());
        mvc.perform(get("/api/experiments")).andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
        mvc.perform(get("/api/comparisons")).andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
        mvc.perform(get("/api/runs")).andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
    }
}
