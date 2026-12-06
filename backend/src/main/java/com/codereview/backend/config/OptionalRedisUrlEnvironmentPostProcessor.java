package com.codereview.backend.config;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Binds {@code REDIS_URL} to {@code spring.data.redis.url} only when non-blank.
 * When {@code REDIS_URL} is absent or blank, {@code spring.data.redis.url} stays unset so Spring Boot
 * falls back cleanly to {@code spring.data.redis.host} and {@code spring.data.redis.port}.
 */
public class OptionalRedisUrlEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String redisUrl = environment.getProperty("REDIS_URL");
        if (redisUrl != null && !redisUrl.isBlank() && !environment.containsProperty("spring.data.redis.url")) {
            environment.getPropertySources().addFirst(
                new MapPropertySource("optionalRedisUrl", Map.of("spring.data.redis.url", redisUrl.trim())));
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
