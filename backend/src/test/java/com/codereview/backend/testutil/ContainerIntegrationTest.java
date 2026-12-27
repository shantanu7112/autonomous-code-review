package com.codereview.backend.testutil;

import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/** Runs the full application against throwaway PostgreSQL and Redis containers shared by all subclasses. */
@SpringBootTest
@ExtendWith(DockerAvailableCondition.class)
public abstract class ContainerIntegrationTest {

    protected static PostgreSQLContainer<?> postgres;
    protected static GenericContainer<?> redis;

    static {
        if (isDockerAvailable()) {
            postgres = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("codereview")
                .withUsername("codereview")
                .withPassword("codereview");
            postgres.start();

            redis = new GenericContainer<>("redis:7-alpine")
                .withExposedPorts(6379);
            redis.start();
        }
    }

    private static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable t) {
            return false;
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        if (postgres != null && postgres.isRunning()) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
        if (redis != null && redis.isRunning()) {
            registry.add("spring.data.redis.host", redis::getHost);
            registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        }
    }
}
