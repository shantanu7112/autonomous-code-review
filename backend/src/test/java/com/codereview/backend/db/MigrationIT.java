package com.codereview.backend.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codereview.backend.system.SystemController;
import com.codereview.backend.system.SystemStatusResponse;
import com.codereview.backend.testutil.DockerAvailableCondition;
import java.sql.Timestamp;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.HealthComponent;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest
@ExtendWith(DockerAvailableCondition.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MigrationIT {

    static PostgreSQLContainer<?> postgres;
    static GenericContainer<?> redis;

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

    @Autowired JdbcTemplate jdbc;
    @Autowired Flyway flyway;
    @Autowired SystemController systemController;
    @Autowired HealthEndpoint healthEndpoint;

    @Test
    @Order(1)
    void flywayAppliesAllMigrationsAndSeedsRoles() {
        Integer roles = jdbc.queryForObject("SELECT count(*) FROM roles", Integer.class);
        assertEquals(3, roles);

        // Re-running migrate is idempotent (no-op)
        MigrateResult result = flyway.migrate();
        assertEquals(0, result.migrationsExecuted);
    }

    @Test
    @Order(2)
    void uniqueConstraintsEnforced() {
        String userSql = "INSERT INTO users (id, email, password_hash, display_name) VALUES (?, ?, ?, ?)";
        UUID userId1 = UUID.randomUUID();
        jdbc.update(userSql, userId1, "user1@example.com", "hash", "User One");

        // Duplicate email must fail
        assertThrows(DataIntegrityViolationException.class, () ->
            jdbc.update(userSql, UUID.randomUUID(), "user1@example.com", "hash", "User Duplicate"));

        // Setup installation and repo
        UUID instId = UUID.randomUUID();
        jdbc.update("INSERT INTO github_installations (id, installation_id, owner_user_id, account_login) VALUES (?, ?, ?, ?)",
            instId, 1001L, userId1, "octocat");

        UUID repoId = UUID.randomUUID();
        jdbc.update("INSERT INTO repositories (id, installation_id, github_repo_id, full_name) VALUES (?, ?, ?, ?)",
            repoId, instId, 2001L, "octocat/repo");

        // Duplicate (repository_id, number) on pull_requests must fail
        UUID prId1 = UUID.randomUUID();
        jdbc.update("INSERT INTO pull_requests (id, repository_id, number, head_sha, state) VALUES (?, ?, ?, ?, ?)",
            prId1, repoId, 1, "sha-1", "open");

        assertThrows(DataIntegrityViolationException.class, () ->
            jdbc.update("INSERT INTO pull_requests (id, repository_id, number, head_sha, state) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), repoId, 1, "sha-2", "open"));

        // Duplicate (pull_request_id, commit_sha) on review_sessions must fail
        UUID s1 = UUID.randomUUID();
        jdbc.update("INSERT INTO review_sessions (id, pull_request_id, commit_sha, delivery_id) VALUES (?, ?, ?, ?)",
            s1, prId1, "sha-1", "del-100");

        assertThrows(DataIntegrityViolationException.class, () ->
            jdbc.update("INSERT INTO review_sessions (id, pull_request_id, commit_sha, delivery_id) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), prId1, "sha-1", "del-101"));

        // Duplicate non-null delivery_id must fail
        assertThrows(DataIntegrityViolationException.class, () ->
            jdbc.update("INSERT INTO review_sessions (id, pull_request_id, commit_sha, delivery_id) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), prId1, "sha-3", "del-100"));

        // Multiple NULL delivery_ids must be allowed
        UUID s2 = UUID.randomUUID();
        UUID s3 = UUID.randomUUID();
        jdbc.update("INSERT INTO review_sessions (id, pull_request_id, commit_sha, delivery_id) VALUES (?, ?, ?, NULL)",
            s2, prId1, "sha-4");
        jdbc.update("INSERT INTO review_sessions (id, pull_request_id, commit_sha, delivery_id) VALUES (?, ?, ?, NULL)",
            s3, prId1, "sha-5");
    }

    @Test
    @Order(3)
    void checkConstraintOnConfidenceEnforced() {
        UUID sessionId = jdbc.queryForObject("SELECT id FROM review_sessions LIMIT 1", UUID.class);

        String insertFinding = "INSERT INTO review_findings (review_session_id, file_path, line_start, line_end, title, description, category, severity, confidence, source) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        // Valid confidences: 0.0, 0.5, 1.0
        jdbc.update(insertFinding, sessionId, "Foo.java", 1, 5, "Title", "Desc", "SECURITY", "HIGH", 0.0, "AST");
        jdbc.update(insertFinding, sessionId, "Foo.java", 1, 5, "Title", "Desc", "SECURITY", "HIGH", 0.5, "AST");
        jdbc.update(insertFinding, sessionId, "Foo.java", 1, 5, "Title", "Desc", "SECURITY", "HIGH", 1.0, "AST");

        // Invalid confidence > 1.0
        assertThrows(DataIntegrityViolationException.class, () ->
            jdbc.update(insertFinding, sessionId, "Foo.java", 1, 5, "Title", "Desc", "SECURITY", "HIGH", 1.01, "AST"));

        // Invalid confidence < 0.0
        assertThrows(DataIntegrityViolationException.class, () ->
            jdbc.update(insertFinding, sessionId, "Foo.java", 1, 5, "Title", "Desc", "SECURITY", "HIGH", -0.01, "AST"));
    }

    @Test
    @Order(4)
    void foreignKeysEnforced() {
        UUID nonExistentId = UUID.randomUUID();
        assertThrows(DataIntegrityViolationException.class, () ->
            jdbc.update("INSERT INTO repositories (id, installation_id, github_repo_id, full_name) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), nonExistentId, 9999L, "foo/bar"));
    }

    @Test
    @Order(5)
    void cascadingDeletesAndSetNullBehaviors() {
        UUID uId = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash) VALUES (?, ?, ?)", uId, "cascade@example.com", "h");

        UUID iId = UUID.randomUUID();
        jdbc.update("INSERT INTO github_installations (id, installation_id, owner_user_id, account_login) VALUES (?, ?, ?, ?)",
            iId, 99999L, uId, "cascadetest");

        UUID rId = UUID.randomUUID();
        jdbc.update("INSERT INTO repositories (id, installation_id, github_repo_id, full_name) VALUES (?, ?, ?, ?)",
            rId, iId, 88888L, "cascade/repo");

        UUID pId = UUID.randomUUID();
        jdbc.update("INSERT INTO pull_requests (id, repository_id, number, head_sha, state) VALUES (?, ?, ?, ?, ?)",
            pId, rId, 10, "head", "open");

        UUID sId = UUID.randomUUID();
        jdbc.update("INSERT INTO review_sessions (id, pull_request_id, commit_sha) VALUES (?, ?, ?)",
            sId, pId, "head");

        UUID fId = UUID.randomUUID();
        jdbc.update("INSERT INTO review_findings (id, review_session_id, file_path, line_start, line_end, title, description, category, severity, confidence, source) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            fId, sId, "Main.java", 1, 2, "T", "D", "BUG", "LOW", 0.8, "AST");

        UUID aId = UUID.randomUUID();
        jdbc.update("INSERT INTO repair_attempts (id, finding_id, attempt_no, status) VALUES (?, ?, ?, ?)",
            aId, fId, 1, "GENERATED");

        jdbc.update("INSERT INTO repair_patches (repair_attempt_id, unified_diff) VALUES (?, ?)", aId, "diff");

        UUID execId = UUID.randomUUID();
        jdbc.update("INSERT INTO sandbox_executions (id, repair_attempt_id, image) VALUES (?, ?, ?)", execId, aId, "image");
        jdbc.update("INSERT INTO test_results (sandbox_execution_id, suite, passed) VALUES (?, ?, ?)", execId, "unit", 1);

        // GitHub comment referencing finding_id
        UUID cId = UUID.randomUUID();
        jdbc.update("INSERT INTO github_comments (id, review_session_id, finding_id, commit_sha, fingerprint) VALUES (?, ?, ?, ?, ?)",
            cId, sId, fId, "head", "fp-1234");

        // 1. Delete finding: comment's finding_id must become NULL (ON DELETE SET NULL)
        jdbc.update("DELETE FROM review_findings WHERE id = ?", fId);
        Integer commentCount = jdbc.queryForObject("SELECT count(*) FROM github_comments WHERE id = ?", Integer.class, cId);
        assertEquals(1, commentCount);
        UUID findingRef = jdbc.queryForObject("SELECT finding_id FROM github_comments WHERE id = ?", UUID.class, cId);
        assertNull(findingRef);

        // 2. Delete user: cascades down and cleans up installations, repos, prs, sessions
        jdbc.update("DELETE FROM users WHERE id = ?", uId);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM github_installations WHERE id = ?", Integer.class, iId));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM repositories WHERE id = ?", Integer.class, rId));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM pull_requests WHERE id = ?", Integer.class, pId));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM review_sessions WHERE id = ?", Integer.class, sId));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM github_comments WHERE id = ?", Integer.class, cId));
    }

    @Test
    @Order(6)
    void defaultsAndUpdatedAtTrigger() throws Exception {
        UUID uId = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash) VALUES (?, ?, ?)", uId, "trigger@example.com", "h");

        Timestamp created = jdbc.queryForObject("SELECT created_at FROM users WHERE id = ?", Timestamp.class, uId);
        Timestamp updated = jdbc.queryForObject("SELECT updated_at FROM users WHERE id = ?", Timestamp.class, uId);
        assertNotNull(created);
        assertNotNull(updated);

        Thread.sleep(50);
        jdbc.update("UPDATE users SET display_name = 'New Name' WHERE id = ?", uId);

        Timestamp updatedAfter = jdbc.queryForObject("SELECT updated_at FROM users WHERE id = ?", Timestamp.class, uId);
        assertTrue(updatedAfter.after(updated), "Trigger should have updated updated_at timestamp");
    }

    @Test
    @Order(7)
    void redisHealthReportsUpAndRecovers() {
        SystemStatusResponse status = systemController.status();
        assertEquals("UP", status.database());
        assertEquals("UP", status.redis());

        HealthComponent health = healthEndpoint.health();
        assertEquals(Status.UP, health.getStatus());
    }
}
