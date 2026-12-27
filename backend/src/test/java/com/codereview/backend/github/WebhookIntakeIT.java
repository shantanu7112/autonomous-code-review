package com.codereview.backend.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.codereview.backend.testutil.ContainerIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/** Exercises webhook intake with real commits, since duplicate and concurrent handling depend on them. */
class WebhookIntakeIT extends ContainerIntegrationTest {

    private static final AtomicInteger IDS = new AtomicInteger(700_000);

    @Autowired WebhookIntakeService intake;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redisTemplate;

    private int installation;
    private int repo;
    private int deliveries;

    @BeforeEach
    void useFreshIds() {
        installation = IDS.incrementAndGet();
        repo = IDS.incrementAndGet();
    }

    private String nextDelivery() {
        return "it-" + installation + "-" + ++deliveries;
    }

    private WebhookResult send(String event, String json) {
        return intake.receive(nextDelivery(), event, json.getBytes(StandardCharsets.UTF_8));
    }

    /** {@code minute} sets GitHub's updated_at, and so the order in which events really happened. */
    private String pull(String action, String sha, String state, int minute) {
        return """
            {"action": "%s", "installation": {"id": %d},
             "repository": {"id": %d, "full_name": "octo/app", "private": false, "default_branch": "main",
                            "owner": {"login": "octo", "type": "Organization"}},
             "pull_request": {"number": 7, "title": "Add login", "body": null, "state": "%s", "merged": false,
                              "draft": false, "user": {"login": "dev"},
                              "head": {"sha": "%s", "ref": "feature"}, "base": {"sha": "base", "ref": "main"},
                              "updated_at": "2026-12-01T10:%02d:00Z"}}
            """.formatted(action, installation, repo, state, sha, minute);
    }

    private WebhookResult sendPull(String action, String sha, String state, int minute) {
        return send("pull_request", pull(action, sha, state, minute));
    }

    private WebhookResult sendInstallation(int id, String action) {
        return send("installation", """
            {"action": "%s", "installation": {"id": %d, "account": {"login": "octo", "type": "Organization"}},
             "repositories": [{"id": %d, "full_name": "octo/app", "private": true}]}
            """.formatted(action, id, repo));
    }

    private WebhookResult sendRepositories(String action, String field) {
        return send("installation_repositories", """
            {"action": "%s", "installation": {"id": %d, "account": {"login": "octo", "type": "Organization"}},
             "%s": [{"id": %d, "full_name": "octo/app", "private": true}]}
            """.formatted(action, installation, field, repo));
    }

    private Map<String, String> jobs() {
        Map<String, String> jobs = new java.util.TreeMap<>();
        jdbc.query("SELECT s.commit_sha, s.status FROM review_sessions s JOIN pull_requests p ON p.id = s.pull_request_id "
            + "JOIN repositories r ON r.id = p.repository_id WHERE r.github_repo_id = ?",
            rs -> { jobs.put(rs.getString(1), rs.getString(2)); }, repo);
        return jobs;
    }

    private String headSha() {
        return jdbc.queryForObject("SELECT p.head_sha FROM pull_requests p JOIN repositories r ON r.id = p.repository_id "
            + "WHERE r.github_repo_id = ?", String.class, repo);
    }

    private boolean repoActive() {
        return Boolean.TRUE.equals(
            jdbc.queryForObject("SELECT active FROM repositories WHERE github_repo_id = ?", Boolean.class, repo));
    }

    @Test
    void openedPullRequestIsStoredWithAQueuedJob() {
        assertEquals(WebhookResult.ACCEPTED, sendPull("opened", "aaa", "open", 1));

        assertEquals(Map.of("aaa", "QUEUED"), jobs());
        Map<String, Object> row = jdbc.queryForMap("SELECT p.title, p.author_login, p.head_ref, p.base_ref, p.state, "
            + "r.full_name, r.private, r.default_branch, i.account_login FROM pull_requests p "
            + "JOIN repositories r ON r.id = p.repository_id JOIN github_installations i ON i.id = r.installation_id "
            + "WHERE r.github_repo_id = ?", repo);
        assertEquals("Add login", row.get("title"));
        assertEquals("dev", row.get("author_login"));
        assertEquals("feature", row.get("head_ref"));
        assertEquals("main", row.get("base_ref"));
        assertEquals("OPEN", row.get("state"));
        assertEquals("octo/app", row.get("full_name"));
        assertEquals(false, row.get("private"));
        assertEquals("main", row.get("default_branch"));
        assertEquals("octo", row.get("account_login"));
        assertEquals("ACCEPTED", jdbc.queryForObject("SELECT outcome FROM webhook_deliveries WHERE delivery_id = ?",
            String.class, "it-" + installation + "-1"));
    }

    @Test
    void workersAreWokenOnlyWhenAJobIsQueued() {
        redisTemplate.delete("review-jobs:wake");
        sendPull("edited", "aaa", "open", 1);
        assertEquals(0L, redisTemplate.opsForList().size("review-jobs:wake"));
        sendPull("synchronize", "bbb", "open", 2);
        assertEquals(1L, redisTemplate.opsForList().size("review-jobs:wake"));
        sendPull("ready_for_review", "bbb", "open", 3); // already queued
        assertEquals(1L, redisTemplate.opsForList().size("review-jobs:wake"));
    }

    @Test
    void sameDeliveryIsProcessedOnce() {
        byte[] body = pull("opened", "aaa", "open", 1).getBytes(StandardCharsets.UTF_8);
        String delivery = nextDelivery();
        assertEquals(WebhookResult.ACCEPTED, intake.receive(delivery, "pull_request", body));
        assertEquals(WebhookResult.DUPLICATE, intake.receive(delivery, "pull_request", body));
        assertEquals(1, jobs().size());
    }

    @Test
    void differentDeliveriesForOneCommitShareAJob() {
        sendPull("opened", "aaa", "open", 1);
        sendPull("ready_for_review", "aaa", "open", 2);
        assertEquals(Map.of("aaa", "QUEUED"), jobs());
    }

    @Test
    void newCommitSupersedesOlderJobs() {
        sendPull("opened", "aaa", "open", 1);
        sendPull("synchronize", "bbb", "open", 2);
        assertEquals(Map.of("aaa", "SUPERSEDED", "bbb", "QUEUED"), jobs());
        assertEquals("bbb", headSha());
    }

    @Test
    void newCommitStopsARunningJobButKeepsFinishedOnes() {
        sendPull("opened", "aaa", "open", 1);
        jdbc.update("UPDATE review_sessions SET status = 'COMPLETED' WHERE commit_sha = 'aaa' AND delivery_id LIKE ?",
            "it-" + installation + "-%");
        sendPull("synchronize", "bbb", "open", 2);
        jdbc.update("UPDATE review_sessions SET status = 'RUNNING', locked_by = 'w', lease_expires_at = now() "
            + "WHERE commit_sha = 'bbb' AND delivery_id LIKE ?", "it-" + installation + "-%");
        sendPull("synchronize", "ccc", "open", 3);
        assertEquals(Map.of("aaa", "COMPLETED", "bbb", "SUPERSEDED", "ccc", "QUEUED"), jobs());
    }

    @Test
    void lateEventCannotReplaceANewerCommit() {
        sendPull("synchronize", "bbb", "open", 2);
        assertEquals(WebhookResult.IGNORED, sendPull("opened", "aaa", "open", 1));
        assertEquals(Map.of("bbb", "QUEUED"), jobs());
        assertEquals("bbb", headSha());
    }

    @Test
    void forcePushBackToAnEarlierCommitQueuesItAgain() {
        sendPull("opened", "aaa", "open", 1);
        sendPull("synchronize", "bbb", "open", 2);
        sendPull("synchronize", "aaa", "open", 3);
        assertEquals(Map.of("aaa", "QUEUED", "bbb", "SUPERSEDED"), jobs());
    }

    @Test
    void closingCancelsTheJobAndReopeningRestoresIt() {
        sendPull("opened", "aaa", "open", 1);
        sendPull("closed", "aaa", "closed", 2);
        assertEquals(Map.of("aaa", "SUPERSEDED"), jobs());
        sendPull("reopened", "aaa", "open", 3);
        assertEquals(Map.of("aaa", "QUEUED"), jobs());
    }

    @Test
    void editingDetailsUpdatesThePullRequestWithoutAJob() {
        assertEquals(WebhookResult.ACCEPTED, sendPull("edited", "aaa", "open", 1));
        assertEquals("aaa", headSha());
        assertEquals(Map.of(), jobs());
    }

    @Test
    void autoReviewOffCreatesNoJob() {
        sendPull("edited", "aaa", "open", 1);
        jdbc.update("UPDATE repositories SET auto_review = FALSE WHERE github_repo_id = ?", repo);
        sendPull("synchronize", "bbb", "open", 2);
        assertEquals("bbb", headSha());
        assertEquals(Map.of(), jobs());
    }

    @Test
    void uninstallingStopsReviewsEvenIfEventsArriveLate() {
        sendInstallation(installation, "created");
        assertEquals(true, repoActive());
        sendInstallation(installation, "deleted");
        assertEquals(false, repoActive());

        assertEquals(WebhookResult.IGNORED, sendInstallation(installation, "created"));
        assertEquals(WebhookResult.IGNORED, sendPull("opened", "aaa", "open", 1));
        assertEquals(false, repoActive());
        assertEquals(Map.of(), jobs());
    }

    @Test
    void reinstallingTakesOverTheRepository() {
        int oldInstallation = installation;
        sendInstallation(oldInstallation, "created");
        sendInstallation(oldInstallation, "deleted");
        installation = IDS.incrementAndGet();
        assertEquals(WebhookResult.ACCEPTED, sendPull("opened", "aaa", "open", 1));
        assertEquals(true, repoActive());
        assertEquals(Map.of("aaa", "QUEUED"), jobs());

        // A late uninstall event from the old installation must not affect the new one.
        sendInstallation(oldInstallation, "deleted");
        assertEquals(true, repoActive());
    }

    @Test
    void suspendingPausesReviews() {
        sendInstallation(installation, "created");
        sendInstallation(installation, "suspend");
        assertEquals(WebhookResult.IGNORED, sendPull("opened", "aaa", "open", 1));
        sendInstallation(installation, "unsuspend");
        assertEquals(WebhookResult.ACCEPTED, sendPull("synchronize", "bbb", "open", 2));
        assertEquals(Map.of("bbb", "QUEUED"), jobs());
    }

    @Test
    void repositoryAccessCanBeRemovedAndAdded() {
        sendRepositories("added", "repositories_added");
        assertEquals(true, repoActive());
        sendRepositories("removed", "repositories_removed");
        assertEquals(false, repoActive());
        assertEquals(WebhookResult.IGNORED, sendPull("opened", "aaa", "open", 1));
        sendRepositories("added", "repositories_added");
        assertEquals(WebhookResult.ACCEPTED, sendPull("opened", "aaa", "open", 1));
    }

    @Test
    void rejectedPayloadLeavesNothingBehindSoItCanBeSentAgain() {
        String delivery = nextDelivery();
        String missingHead = pull("opened", "aaa", "open", 1).replace("\"head\"", "\"other\"");
        assertThrows(InvalidWebhookPayloadException.class, () ->
            intake.receive(delivery, "pull_request", missingHead.getBytes(StandardCharsets.UTF_8)));
        assertThrows(InvalidWebhookPayloadException.class, () ->
            intake.receive(delivery, "pull_request", "not json".getBytes(StandardCharsets.UTF_8)));
        assertEquals(WebhookResult.ACCEPTED, intake.receive(delivery, "pull_request",
            pull("opened", "aaa", "open", 1).getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void concurrentEventsForANewRepositoryDoNotConflict() throws Exception {
        String shared = nextDelivery();
        List<String[]> events = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            events.add(new String[] {shared, pull("opened", "sha1", "open", 1)});
        }
        for (int i = 2; i <= 9; i++) {
            events.add(new String[] {nextDelivery(), pull("synchronize", "sha" + i, "open", i)});
        }
        Collections.shuffle(events);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(events.size());
        try {
            List<Future<WebhookResult>> results = events.stream().map(e -> pool.submit(() -> {
                start.await();
                return intake.receive(e[0], "pull_request", e[1].getBytes(StandardCharsets.UTF_8));
            })).toList();
            start.countDown();
            int duplicates = 0;
            for (Future<WebhookResult> result : results) {
                duplicates += result.get() == WebhookResult.DUPLICATE ? 1 : 0;
            }
            assertEquals(3, duplicates);
        } finally {
            pool.shutdownNow();
        }

        assertEquals("sha9", headSha());
        assertEquals("QUEUED", jobs().get("sha9"));
        assertEquals(1, jobs().values().stream().filter("QUEUED"::equals).count());
    }
}
