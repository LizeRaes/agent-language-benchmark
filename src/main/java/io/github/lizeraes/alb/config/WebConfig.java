package io.github.lizeraes.alb.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AlbProperties properties;

    public WebConfig(AlbProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("http://localhost:5173", "http://127.0.0.1:5173")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path frontend = properties.getFrontendDir().toAbsolutePath();
        if (Files.isDirectory(frontend)) {
            registry.addResourceHandler("/**")
                    .addResourceLocations(frontend.toUri().toString())
                    .resourceChain(true)
                    .addResolver(new PathResourceResolver() {
                        @Override
                        protected Resource getResource(String resourcePath, Resource location) throws IOException {
                            Resource resource = super.getResource(resourcePath, location);
                            if (resource != null && resource.exists()) {
                                return resource;
                            }
                            Path index = frontend.resolve("index.html");
                            if (Files.isRegularFile(index) && !resourcePath.startsWith("api/")) {
                                return new FileSystemResource(index);
                            }
                            return null;
                        }
                    });
        }
    }

    @Component
    @Order(0)
    static class SpaIndexFilter extends OncePerRequestFilter {
        private final AlbProperties properties;

        SpaIndexFilter(AlbProperties properties) {
            this.properties = properties;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
                throws ServletException, IOException {
            String path = request.getRequestURI();
            if (path.startsWith("/api") || path.contains(".")) {
                filterChain.doFilter(request, response);
                return;
            }
            Path index = properties.getFrontendDir().toAbsolutePath().resolve("index.html");
            if (Files.isRegularFile(index) && ("GET".equalsIgnoreCase(request.getMethod()) || "HEAD".equalsIgnoreCase(request.getMethod()))) {
                request.getRequestDispatcher("/index.html").forward(request, response);
                return;
            }
            filterChain.doFilter(request, response);
        }
    }
}
