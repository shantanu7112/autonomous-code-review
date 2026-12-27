package com.codereview.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codereview.backend.CodeReviewBackendApplication;
import com.codereview.backend.testutil.MockRepositories;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class RedisConfigProfileTest {

    private static final String EXCLUDE_DB =
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
        + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
        + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration";

    @Test
    void localAndTestProfilesStartWithoutRedisUrlAndKeepRedisEnabled() {
        for (String profile : new String[] {"local", "test"}) {
            try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(CodeReviewBackendApplication.class)
                .initializers(new MockRepositories())
                    .web(WebApplicationType.SERVLET)
                    .profiles(profile)
                    .properties(
                        "server.port=0",
                        "spring.autoconfigure.exclude=" + EXCLUDE_DB,
                        "management.endpoint.health.validate-group-membership=false"
                    )
                    .run()) {
                DataRedisProperties props = ctx.getBean(DataRedisProperties.class);
                assertNull(props.getUrl(), "spring.data.redis.url must be null when REDIS_URL is absent");
                assertEquals("localhost", props.getHost());
                assertEquals(6379, props.getPort());
                assertTrue(ctx.getEnvironment().getProperty("management.health.redis.enabled", Boolean.class, true));
            }
        }
    }

    @Test
    void blankRedisUrlLeavesRedisUrlUnset() {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(CodeReviewBackendApplication.class)
                .initializers(new MockRepositories())
                .web(WebApplicationType.SERVLET)
                .profiles("local")
                .properties(
                    "server.port=0",
                    "REDIS_URL=   ",
                    "spring.autoconfigure.exclude=" + EXCLUDE_DB,
                    "management.endpoint.health.validate-group-membership=false"
                )
                .run()) {
            DataRedisProperties props = ctx.getBean(DataRedisProperties.class);
            assertNull(props.getUrl());
        }
    }

    @Test
    void prodProfileStartsWithoutRedisUrlAndBindsWhenProvided() {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(CodeReviewBackendApplication.class)
                .initializers(new MockRepositories())
                .web(WebApplicationType.SERVLET)
                .profiles("prod")
                .properties(
                    "server.port=0",
                    "DB_URL=jdbc:postgresql://localhost:5432/codereview",
                    "DB_PASSWORD=secret-for-test",
                    "GITHUB_WEBHOOK_SECRET=secret-for-test",
                    "spring.autoconfigure.exclude=" + EXCLUDE_DB,
                    "management.endpoint.health.validate-group-membership=false"
                )
                .run()) {
            DataRedisProperties props = ctx.getBean(DataRedisProperties.class);
            assertNull(props.getUrl());
            assertTrue(ctx.getEnvironment().getProperty("management.health.redis.enabled", Boolean.class, true));
        }

        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(CodeReviewBackendApplication.class)
                .initializers(new MockRepositories())
                .web(WebApplicationType.SERVLET)
                .profiles("prod")
                .properties(
                    "server.port=0",
                    "DB_URL=jdbc:postgresql://localhost:5432/codereview",
                    "DB_PASSWORD=secret-for-test",
                    "GITHUB_WEBHOOK_SECRET=secret-for-test",
                    "REDIS_URL=redis://redis-prod:6380/2",
                    "spring.autoconfigure.exclude=" + EXCLUDE_DB,
                    "management.endpoint.health.validate-group-membership=false"
                )
                .run()) {
            DataRedisProperties props = ctx.getBean(DataRedisProperties.class);
            assertEquals("redis://redis-prod:6380/2", props.getUrl());
        }
    }
}
