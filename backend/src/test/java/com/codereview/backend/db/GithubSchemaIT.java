package com.codereview.backend.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codereview.backend.github.FileChangeStatus;
import com.codereview.backend.github.GithubInstallation;
import com.codereview.backend.github.GithubInstallationRepository;
import com.codereview.backend.github.GithubRepository;
import com.codereview.backend.github.GithubRepositoryRepository;
import com.codereview.backend.github.PullRequest;
import com.codereview.backend.github.PullRequestFile;
import com.codereview.backend.github.PullRequestFileRepository;
import com.codereview.backend.github.PullRequestRepository;
import com.codereview.backend.github.PullRequestState;
import com.codereview.backend.github.WebhookDelivery;
import com.codereview.backend.github.WebhookDeliveryRepository;
import com.codereview.backend.github.WebhookOutcome;
import com.codereview.backend.review.ReviewSession;
import com.codereview.backend.review.ReviewSessionRepository;
import com.codereview.backend.review.ReviewStatus;
import com.codereview.backend.testutil.ContainerIntegrationTest;
import com.codereview.backend.user.User;
import com.codereview.backend.user.UserRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.Transactional;

/** Verifies the V3 schema and its entity mappings. Each test rolls back. */
@Transactional
class GithubSchemaIT extends ContainerIntegrationTest {

    @Autowired EntityManager em;
    @Autowired UserRepository users;
    @Autowired GithubInstallationRepository installations;
    @Autowired GithubRepositoryRepository repositories;
    @Autowired PullRequestRepository pullRequests;
    @Autowired PullRequestFileRepository files;
    @Autowired WebhookDeliveryRepository deliveries;
    @Autowired ReviewSessionRepository sessions;

    private PullRequest savePullRequest() {
        GithubInstallation installation = installations.saveAndFlush(new GithubInstallation(501L, "octo-org"));
        GithubRepository repository =
            repositories.saveAndFlush(new GithubRepository(installation, 601L, "octo-org/app"));
        return pullRequests.saveAndFlush(new PullRequest(repository, 7, "sha-1", PullRequestState.OPEN));
    }

    @Test
    void installationExistsWithoutOwnerAndIsClaimedByGithubUserLater() {
        installations.saveAndFlush(new GithubInstallation(501L, "octo-org"));
        em.clear();

        GithubInstallation installation = installations.findByInstallationId(501L).orElseThrow();
        assertNull(installation.getOwner());
        assertTrue(installation.isActive());

        installation.setOwner(users.saveAndFlush(new User(42L, "octocat")));
        installation.setAccountType("Organization");
        em.flush();
        em.clear();

        User owner = users.findByGithubUserId(42L).orElseThrow();
        assertNull(owner.getEmail());
        assertNull(owner.getPasswordHash());
        assertEquals("octocat", installations.findByInstallationId(501L).orElseThrow().getOwner().getGithubLogin());
    }

    @Test
    void repositoryDefaultsAndJsonSettingsRoundTrip() {
        GithubRepository saved = savePullRequest().getRepository();
        saved.setSettings(Map.of("minSeverity", "HIGH"));
        em.flush();
        em.clear();

        GithubRepository loaded = repositories.findByGithubRepoId(601L).orElseThrow();
        assertEquals(Map.of("minSeverity", "HIGH"), loaded.getSettings());
        assertTrue(loaded.isPrivateRepository());
        assertTrue(loaded.isActive());
        assertTrue(loaded.isAutoReview());
    }

    @Test
    void pullRequestAndFilesRoundTripPerCommit() {
        PullRequest pr = savePullRequest();
        Instant updated = Instant.parse("2026-12-01T10:00:00Z");
        pr.setDescription("Adds login");
        pr.setHeadRef("feature/login");
        pr.setBaseRef("main");
        pr.setBaseSha("base-1");
        pr.setDraft(true);
        pr.setGithubUpdatedAt(updated);

        PullRequestFile renamed = new PullRequestFile(pr, "sha-1", "b/New.java", FileChangeStatus.RENAMED);
        renamed.setPreviousPath("b/Old.java");
        renamed.setAdditions(3);
        renamed.setPatch("@@ -1 +1 @@");
        files.saveAllAndFlush(List.of(
            renamed,
            new PullRequestFile(pr, "sha-1", "a/logo.png", FileChangeStatus.ADDED),
            new PullRequestFile(pr, "sha-2", "b/New.java", FileChangeStatus.MODIFIED)));
        em.clear();

        PullRequest loaded = pullRequests
            .findByRepositoryAndNumber(repositories.findByGithubRepoId(601L).orElseThrow(), 7).orElseThrow();
        assertEquals("Adds login", loaded.getDescription());
        assertEquals("feature/login", loaded.getHeadRef());
        assertEquals("main", loaded.getBaseRef());
        assertEquals("base-1", loaded.getBaseSha());
        assertTrue(loaded.isDraft());
        assertEquals(updated, loaded.getGithubUpdatedAt());
        assertEquals(PullRequestState.OPEN, loaded.getState());

        List<PullRequestFile> firstCommit = files.findByPullRequestAndCommitShaOrderByFilePath(loaded, "sha-1");
        assertEquals(List.of("a/logo.png", "b/New.java"),
            firstCommit.stream().map(PullRequestFile::getFilePath).toList());
        assertNull(firstCommit.get(0).getPatch());
        assertEquals("b/Old.java", firstCommit.get(1).getPreviousPath());
        assertEquals(3, firstCommit.get(1).getAdditions());
    }

    @Test
    void everyFileStatusIsAcceptedByTheDatabase() {
        PullRequest pr = savePullRequest();
        for (FileChangeStatus status : FileChangeStatus.values()) {
            files.saveAndFlush(new PullRequestFile(pr, "sha-1", status.name(), status));
        }
        assertEquals(FileChangeStatus.values().length, files.findByPullRequestAndCommitShaOrderByFilePath(pr, "sha-1").size());
    }

    @Test
    void sameFileCannotBeRecordedTwiceForOneCommit() {
        PullRequest pr = savePullRequest();
        files.saveAndFlush(new PullRequestFile(pr, "sha-1", "A.java", FileChangeStatus.ADDED));
        assertThrows(DataIntegrityViolationException.class, () ->
            files.saveAndFlush(new PullRequestFile(pr, "sha-1", "A.java", FileChangeStatus.MODIFIED)));
    }

    @Test
    void duplicateDeliveryIsRejected() {
        WebhookDelivery saved = deliveries.saveAndFlush(
            new WebhookDelivery("guid-1", "pull_request", "opened", WebhookOutcome.ACCEPTED));
        assertNotNull(saved.getReceivedAt());
        assertTrue(deliveries.existsByDeliveryId("guid-1"));
        assertFalse(deliveries.existsByDeliveryId("guid-2"));
        assertThrows(DataIntegrityViolationException.class, () -> deliveries.saveAndFlush(
            new WebhookDelivery("guid-1", "installation", null, WebhookOutcome.IGNORED)));
    }

    @Test
    void newSessionIsQueuedAndDatabaseTimestampsAreReadBack() {
        ReviewSession session = sessions.saveAndFlush(new ReviewSession(savePullRequest(), "sha-1", "guid-1"));
        assertEquals(ReviewStatus.QUEUED, session.getStatus());
        assertEquals(0, session.getAttempts());
        assertNotNull(session.getNextAttemptAt());
        assertNotNull(session.getCreatedAt());
        assertNotNull(session.getUpdatedAt());
    }

    @Test
    void everyReviewStatusIsAcceptedByTheDatabase() {
        ReviewSession session = sessions.saveAndFlush(new ReviewSession(savePullRequest(), "sha-1", "guid-1"));
        session.setLockedBy("worker-1");
        session.setLeaseExpiresAt(Instant.now().plusSeconds(60));
        for (ReviewStatus status : ReviewStatus.values()) {
            session.setStatus(status);
            sessions.saveAndFlush(session);
        }
        em.clear();
        ReviewSession loaded = sessions.findByPullRequestAndCommitSha(
            pullRequests.findById(session.getPullRequest().getId()).orElseThrow(), "sha-1").orElseThrow();
        assertEquals("worker-1", loaded.getLockedBy());
    }

    @Test
    void runningSessionRequiresALease() {
        ReviewSession session = sessions.saveAndFlush(new ReviewSession(savePullRequest(), "sha-1", null));
        session.setStatus(ReviewStatus.RUNNING);
        assertThrows(DataIntegrityViolationException.class, () -> sessions.saveAndFlush(session));
    }

    @Test
    void userNeedsAWayToSignIn() {
        User user = new User(null, null);
        user.setEmail("nobody@example.com");
        assertThrows(DataIntegrityViolationException.class, () -> users.saveAndFlush(user));
    }

    @Test
    void upgradeFromV2KeepsExistingRows() {
        // A separate schema and connection, so this is independent of the application's own migrations.
        String url = postgres.getJdbcUrl() + (postgres.getJdbcUrl().contains("?") ? "&" : "?") + "currentSchema=upgrade";
        DriverManagerDataSource upgrade =
            new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(upgrade).schemas("upgrade").target("2").load().migrate();

        JdbcTemplate old = new JdbcTemplate(upgrade);
        old.update("INSERT INTO users (email, password_hash) VALUES ('old@example.com', 'hash')");
        old.update("INSERT INTO github_installations (installation_id, owner_user_id, account_login) "
            + "SELECT 1, id, 'old' FROM users");
        old.update("INSERT INTO repositories (installation_id, github_repo_id, full_name) "
            + "SELECT id, 2, 'old/repo' FROM github_installations");
        old.update("INSERT INTO pull_requests (repository_id, number, head_sha, state) "
            + "SELECT id, 3, 'sha', 'OPEN' FROM repositories");
        old.update("INSERT INTO review_sessions (pull_request_id, commit_sha) SELECT id, 'sha' FROM pull_requests");

        Flyway.configure().dataSource(upgrade).schemas("upgrade").load().migrate();

        Map<String, Object> row = old.queryForMap("SELECT u.email, r.active, p.draft, s.status, s.attempts, "
            + "s.next_attempt_at FROM review_sessions s JOIN pull_requests p ON p.id = s.pull_request_id "
            + "JOIN repositories r ON r.id = p.repository_id JOIN github_installations i ON i.id = r.installation_id "
            + "JOIN users u ON u.id = i.owner_user_id");
        assertEquals("old@example.com", row.get("email"));
        assertEquals(true, row.get("active"));
        assertEquals(false, row.get("draft"));
        assertEquals("QUEUED", row.get("status"));
        assertEquals(0, row.get("attempts"));
        assertNotNull(row.get("next_attempt_at"));
    }
}
