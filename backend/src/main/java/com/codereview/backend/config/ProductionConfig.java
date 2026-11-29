package com.codereview.backend.config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration
@Profile("prod")
public class ProductionConfig {

    private final Environment environment;

    public ProductionConfig(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void validateRequiredProperties() {
        validateProperty("DB_URL", "spring.datasource.url");
        validateProperty("DB_PASSWORD", "spring.datasource.password");
        validateProperty("GITHUB_WEBHOOK_SECRET", "app.github.webhook-secret");
    }

    private void validateProperty(String envVarName, String springPropertyName) {
        String envVal = environment.getProperty(envVarName);
        String propVal = environment.getProperty(springPropertyName);
        String effective = (envVal != null && !envVal.isBlank()) ? envVal : propVal;

        if (effective == null || effective.isBlank()) {
            throw new IllegalStateException(
                "Production startup failed: Required environment variable '" + envVarName +
                "' (property '" + springPropertyName + "') is missing or blank."
            );
        }
    }
}
