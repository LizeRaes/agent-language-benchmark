package io.github.lizeraes.alb;

import io.github.lizeraes.alb.config.DotenvLoader;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class AgentLanguageBenchmarkApplication {

    public static void main(String[] args) {
        DotenvLoader.load();
        SpringApplication.run(AgentLanguageBenchmarkApplication.class, args);
    }
}
