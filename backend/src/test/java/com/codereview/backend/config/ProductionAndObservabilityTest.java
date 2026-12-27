package com.codereview.backend.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.codereview.backend.CodeReviewBackendApplication;
import com.codereview.backend.testutil.MockRepositories;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import javax.sql.DataSource;

@SpringBootTest
@AutoConfigureMockMvc
@Import(ProductionAndObservabilityTest.TestHealthConfig.class)
@ContextConfiguration(initializers = MockRepositories.class)
@TestPropertySource(properties = {
    "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration,org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
    "app.github.webhook-secret=test-secret"
})
class ProductionAndObservabilityTest {

    @TestConfiguration
    static class TestHealthConfig {
        @Bean("dbHealthContributor")
        HealthIndicator dbHealthIndicator() {
            return () -> Health.up().build();
        }

        @Bean("redisHealthContributor")
        HealthIndicator redisHealthIndicator() {
            return () -> Health.up().build();
        }
    }

    @Autowired MockMvc mvc;
    @MockitoBean DataSource dataSource;
    @MockitoBean RedisConnectionFactory redisConnectionFactory;

    @Test
    void prodProfileStartupFailsWhenRequiredEnvVarsMissing() {
        SpringApplicationBuilder app = new SpringApplicationBuilder(CodeReviewBackendApplication.class)
                .initializers(new MockRepositories())
            .profiles("prod")
            .properties(
                "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration,org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
                "management.endpoint.health.validate-group-membership=false"
            );

        Exception ex = assertThrows(Exception.class, () -> app.run());
        assertNotNull(ex);

        String fullMessage = "";
        Throwable current = ex;
        while (current != null) {
            fullMessage += " " + current.getMessage();
            current = current.getCause();
        }
        assertTrue(
            fullMessage.contains("Production startup failed") ||
            fullMessage.contains("Could not resolve placeholder 'DB_URL'") ||
            fullMessage.contains("DB_URL"),
            "Expected failure message regarding DB_URL, got: " + fullMessage
        );
    }

    @Test
    void prodProfileStartupFailsWhenRequiredEnvVarsBlank() {
        SpringApplicationBuilder app = new SpringApplicationBuilder(CodeReviewBackendApplication.class)
                .initializers(new MockRepositories())
            .profiles("prod")
            .properties(
                "DB_URL=   ",
                "DB_PASSWORD=   ",
                "GITHUB_WEBHOOK_SECRET=   ",
                "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration,org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
                "management.endpoint.health.validate-group-membership=false"
            );

        Exception ex = assertThrows(Exception.class, () -> app.run());
        assertNotNull(ex);

        String fullMessage = "";
        Throwable current = ex;
        while (current != null) {
            fullMessage += " " + current.getMessage();
            current = current.getCause();
        }
        assertTrue(
            fullMessage.contains("Production startup failed") || fullMessage.contains("missing or blank"),
            "Expected missing/blank error message, got: " + fullMessage
        );
    }

    @Test
    void actuatorExposesOnlyHealthInfoPrometheus() throws Exception {
        // /actuator/health is exposed and does not leak details anonymously
        mvc.perform(get("/actuator/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.components").doesNotExist())
            .andExpect(jsonPath("$.details").doesNotExist());

        // Sensitive actuator endpoints are NOT exposed to anonymous requests (returns 401)
        mvc.perform(get("/actuator/env"))
            .andExpect(status().isUnauthorized());

        // Even with authentication, sensitive actuator endpoints are not exposed (returns 404)
        mvc.perform(get("/actuator/env").with(user("admin")))
            .andExpect(status().isNotFound());

        mvc.perform(get("/actuator/beans").with(user("admin")))
            .andExpect(status().isNotFound());

        mvc.perform(get("/actuator/heapdump").with(user("admin")))
            .andExpect(status().isNotFound());
    }

    @Test
    void logsDoNotContainAuthHeaderOrWebhookBody() throws Exception {
        Logger rootLogger = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        rootLogger.addAppender(listAppender);

        String secretToken = "super-secret-auth-token-98765";
        String sensitivePayload = "{\"secret_webhook_data_xyz\":\"do-not-log-me\"}";

        try {
            mvc.perform(post("/api/v1/webhooks/github")
                    .header("Authorization", "Bearer " + secretToken)
                    .header("X-GitHub-Event", "pull_request")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(sensitivePayload))
                .andReturn();

            for (ILoggingEvent event : listAppender.list) {
                String formattedMessage = event.getFormattedMessage();
                assertFalse(
                    formattedMessage.contains(secretToken),
                    "Log leaked Authorization header token: " + formattedMessage
                );
                assertFalse(
                    formattedMessage.contains("do-not-log-me"),
                    "Log leaked webhook body payload: " + formattedMessage
                );
            }
        } finally {
            rootLogger.detachAppender(listAppender);
        }
    }
}
