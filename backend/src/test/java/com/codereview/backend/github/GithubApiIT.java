package com.codereview.backend.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codereview.backend.review.JobSupersededException;
import com.codereview.backend.review.ReviewSessionRepository;
import com.codereview.backend.review.RetryLaterException;
import com.codereview.backend.testutil.ContainerIntegrationTest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/** Runs the GitHub client, the pull request fetcher and the sync against a fake GitHub API. */
class GithubApiIT extends ContainerIntegrationTest {

    private static final AtomicInteger IDS = new AtomicInteger(1_100_000);
    private static KeyPair key;

    private record Response(int status, String body, Map<String, String> headers) {}

    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired RestClient.Builder restClient;
    @Autowired WebhookIntakeService intake;
    @Autowired GithubInstallationRepository installations;
    @Autowired PullRequestRepository pullRequests;
    @Autowired PullRequestFileRepository files;
    @Autowired ReviewSessionRepository sessions;

    private final Map<String, Deque<Response>> routes = new ConcurrentHashMap<>();
    private final List<String> badRequests = Collections.synchronizedList(new java.util.ArrayList<>());
    private final AtomicInteger tokensIssued = new AtomicInteger();
    private HttpServer server;
    private int installation;
    private int repo;
    private String name;
    private PullRequestFetcher fetcher;
    private GithubSync sync;

    @BeforeAll
    static void createKey() throws Exception {
        key = GithubAppConfigTest.newKey();
    }

    @BeforeEach
    void startFakeGithub() throws Exception {
        installation = IDS.incrementAndGet();
        repo = IDS.incrementAndGet();
        name = "octo/app" + repo;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
        GithubClient client = new GithubClient(
            restClient.baseUrl("http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort())
                .requestFactory(new SimpleClientHttpRequestFactory()),
            new GithubAppJwt("123", GithubAppConfigTest.pkcs1Pem(key)));
        fetcher = new PullRequestFetcher(client, intake, sessions, pullRequests, files, transactions);
        sync = new GithubSync(client, intake, installations, pullRequests);
    }

    @AfterEach
    void stopFakeGithub() {
        server.stop(0);
        assertEquals(List.of(), badRequests, "requests with the wrong credentials");
    }

    private void handle(HttpExchange exchange) throws IOException {
        String uri = exchange.getRequestURI().toString();
        String auth = String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")).replace("Bearer ", "");
        Response response;
        try {
            boolean asApp = uri.startsWith("/app/");
            if (asApp ? !GithubAppConfigTest.isSignedBy(key, auth) : !auth.startsWith("token-" + installation + "-")) {
                badRequests.add(uri);
            }
            if (uri.equals("/app/installations/" + installation + "/access_tokens")) {
                response = new Response(201, "{\"token\":\"token-%d-%d\",\"expires_at\":\"2099-01-01T00:00:00Z\"}"
                    .formatted(installation, tokensIssued.incrementAndGet()), Map.of());
            } else {
                // Several responses for one route are used in order, and the last one repeats.
                Deque<Response> queue = routes.get(uri);
                response = queue == null ? new Response(404, "{}", Map.of())
                    : queue.size() > 1 ? queue.poll() : queue.peek();
            }
        } catch (Exception e) {
            badRequests.add(uri + " " + e);
            response = new Response(500, "{}", Map.of());
        }
        byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        response.headers().forEach(exchange.getResponseHeaders()::add);
        exchange.sendResponseHeaders(response.status(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private void on(String uri, String... bodies) {
        Deque<Response> queue = new ArrayDeque<>();
        for (String body : bodies) {
            queue.add(new Response(200, body, Map.of()));
        }
        routes.put(uri, queue);
    }

    private void onError(String uri, int status, Map<String, String> headers) {
        routes.put(uri, new ArrayDeque<>(List.of(new Response(status, "{\"message\":\"private detail\"}", headers))));
    }

    private String repoJson() {
        return """
            {"id": %d, "full_name": "%s", "private": true, "default_branch": "main",
             "owner": {"login": "octo", "type": "User"}}""".formatted(repo, name);
    }

    private String pull(int number, String sha, String state, int minute) {
        return """
            {"number": %d, "title": "T", "body": "B", "state": "%s", "draft": false, "user": {"login": "dev"},
             "head": {"sha": "%s", "ref": "feature"}, "base": {"sha": "base", "ref": "main", "repo": %s},
             "updated_at": "2026-12-01T10:%02d:00Z"}""".formatted(number, state, sha, repoJson(), minute);
    }

    private String pullUri(int number) {
        return "/repos/" + name + "/pulls/" + number;
    }

    private String filesUri(int number, int page) {
        return pullUri(number) + "/files?per_page=100&page=" + page;
    }

    private static String file(String path) {
        return "{\"filename\":\"%s\",\"status\":\"modified\",\"additions\":2,\"deletions\":1,\"patch\":\"@@\"}".formatted(path);
    }

    private void onSync(String installationsJson, String reposJson, String pullsJson) {
        on("/app/installations?per_page=100&page=1", installationsJson);
        on("/installation/repositories?per_page=100&page=1", "{\"repositories\": " + reposJson + "}");
        on("/repos/" + name + "/pulls?state=open&per_page=100&page=1", pullsJson);
    }

    private String installationJson(String suspendedAt) {
        return "[{\"id\": %d, \"account\": {\"login\": \"octo\", \"type\": \"User\"}, \"suspended_at\": %s}]"
            .formatted(installation, suspendedAt);
    }

    private Map<String, String> jobs() {
        Map<String, String> jobs = new TreeMap<>();
        jdbc.query("SELECT s.commit_sha, s.status FROM review_sessions s JOIN pull_requests p ON p.id = s.pull_request_id "
            + "JOIN repositories r ON r.id = p.repository_id WHERE r.github_repo_id = ?",
            rs -> { jobs.put(rs.getString(1), rs.getString(2)); }, repo);
        return jobs;
    }

    private boolean repoActive() {
        return Boolean.TRUE.equals(
            jdbc.queryForObject("SELECT active FROM repositories WHERE github_repo_id = ?", Boolean.class, repo));
    }

    /** Records pull request 7 as a webhook would, and returns its queued job. */
    private UUID queueJob(String sha) throws Exception {
        intake.syncPullRequest(installation, new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()
            .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .readValue(pull(7, sha, "open", 1), GithubWebhookPayload.Pull.class));
        return jdbc.queryForObject("SELECT s.id FROM review_sessions s JOIN pull_requests p ON p.id = s.pull_request_id "
            + "JOIN repositories r ON r.id = p.repository_id WHERE r.github_repo_id = ? AND s.commit_sha = ?",
            UUID.class, repo, sha);
    }

    private List<Map<String, Object>> storedFiles() {
        return jdbc.queryForList("SELECT f.* FROM pull_request_files f JOIN pull_requests p ON p.id = f.pull_request_id "
            + "JOIN repositories r ON r.id = p.repository_id WHERE r.github_repo_id = ? ORDER BY f.file_path", repo);
    }

    @Test
    void fetchesAllPagesOfFilesAndCanBeRepeated() throws Exception {
        UUID job = queueJob("aaa");
        on(pullUri(7), pull(7, "aaa", "open", 1));
        on(filesUri(7, 1), IntStream.range(0, 100).mapToObj(i -> file("src/F%03d.java".formatted(i)))
            .collect(Collectors.joining(",", "[", "]")));
        on(filesUri(7, 2), """
            [{"filename": "z/New.java", "previous_filename": "z/Old.java", "status": "renamed",
              "additions": 0, "deletions": 0}]""");

        fetcher.process(job);
        fetcher.process(job);

        List<Map<String, Object>> stored = storedFiles();
        assertEquals(101, stored.size());
        assertEquals("src/F000.java", stored.get(0).get("file_path"));
        assertEquals("aaa", stored.get(0).get("commit_sha"));
        assertEquals(2, stored.get(0).get("additions"));
        assertEquals("@@", stored.get(0).get("patch"));
        assertEquals("RENAMED", stored.get(100).get("status"));
        assertEquals("z/Old.java", stored.get(100).get("previous_path"));
        assertNull(stored.get(100).get("patch"));
        assertEquals(1, tokensIssued.get(), "the token should be reused");
    }

    @Test
    void newerCommitOnGithubReplacesTheJobEvenWithoutAWebhook() throws Exception {
        UUID job = queueJob("aaa");
        on(pullUri(7), pull(7, "bbb", "open", 2));
        assertThrows(JobSupersededException.class, () -> fetcher.process(job));
        assertEquals(Map.of("aaa", "SUPERSEDED", "bbb", "QUEUED"), jobs());
    }

    @Test
    void commitPushedWhileListingFilesIsNoticed() throws Exception {
        UUID job = queueJob("aaa");
        on(pullUri(7), pull(7, "aaa", "open", 1), pull(7, "bbb", "open", 2));
        on(filesUri(7, 1), "[" + file("A.java") + "]");
        assertThrows(JobSupersededException.class, () -> fetcher.process(job));
        assertEquals(List.of(), storedFiles());
        assertEquals("QUEUED", jobs().get("bbb"));
    }

    @Test
    void closedPullRequestEndsTheJob() throws Exception {
        UUID job = queueJob("aaa");
        on(pullUri(7), pull(7, "aaa", "closed", 2));
        assertThrows(JobSupersededException.class, () -> fetcher.process(job));
        assertEquals(Map.of("aaa", "SUPERSEDED"), jobs());
    }

    @Test
    void errorsAreClassifiedWithoutLeakingDetails() throws Exception {
        UUID job = queueJob("aaa");
        onError(pullUri(7), 404, Map.of());
        assertThrows(GithubNotFoundException.class, () -> fetcher.process(job));

        onError(pullUri(7), 429, Map.of("Retry-After", "120"));
        assertEquals(120, assertThrows(RetryLaterException.class, () -> fetcher.process(job)).getDelay().toSeconds());

        long reset = System.currentTimeMillis() / 1000 + 600;
        onError(pullUri(7), 403, Map.of("X-RateLimit-Remaining", "0", "X-RateLimit-Reset", String.valueOf(reset)));
        long delay = assertThrows(RetryLaterException.class, () -> fetcher.process(job)).getDelay().toSeconds();
        assertTrue(delay > 590 && delay <= 601, "delay was " + delay);

        onError(pullUri(7), 502, Map.of());
        RuntimeException e = assertThrows(IllegalStateException.class, () -> fetcher.process(job));
        assertFalse(e.toString().contains("private detail"));
        assertNull(e.getCause());
    }

    @Test
    void rejectedTokenIsReplacedOnTheNextAttempt() throws Exception {
        UUID job = queueJob("aaa");
        onError(pullUri(7), 401, Map.of());
        assertThrows(IllegalStateException.class, () -> fetcher.process(job));
        on(pullUri(7), pull(7, "aaa", "open", 1));
        on(filesUri(7, 1), "[]");
        fetcher.process(job);
        assertEquals(2, tokensIssued.get());
    }

    @Test
    void syncFindsMissedPullRequestsAndNoticesClosedOnes() {
        onSync(installationJson("null"), "[" + repoJson() + "]", "[" + pull(7, "aaa", "open", 1) + "]");
        sync.run();
        sync.run();
        assertEquals(Map.of("aaa", "QUEUED"), jobs());
        assertEquals("octo", jdbc.queryForObject("SELECT account_login FROM github_installations WHERE installation_id = ?",
            String.class, installation));

        on("/repos/" + name + "/pulls?state=open&per_page=100&page=1", "[]");
        on(pullUri(7), pull(7, "aaa", "closed", 2).replace("\"draft\"", "\"merged\": true, \"draft\""));
        sync.run();
        assertEquals(Map.of("aaa", "SUPERSEDED"), jobs());
        assertEquals("MERGED", jdbc.queryForObject("SELECT p.state FROM pull_requests p JOIN repositories r "
            + "ON r.id = p.repository_id WHERE r.github_repo_id = ?", String.class, repo));
    }

    @Test
    void syncNoticesRemovedRepositoriesAndInstallations() {
        onSync(installationJson("null"), "[" + repoJson() + "]", "[]");
        sync.run();
        assertTrue(repoActive());

        on("/installation/repositories?per_page=100&page=1", "{\"repositories\": []}");
        sync.run();
        assertFalse(repoActive());

        on("/installation/repositories?per_page=100&page=1", "{\"repositories\": [" + repoJson() + "]}");
        sync.run();
        assertTrue(repoActive());

        // Missing from the list but still installed: must be kept, because a removal is permanent.
        on("/app/installations?per_page=100&page=1", "[]");
        on("/app/installations/" + installation, installationJson("null").replaceAll("^\\[|]$", ""));
        sync.run();
        assertTrue(repoActive());

        routes.remove("/app/installations/" + installation);
        sync.run();
        assertFalse(repoActive());
    }

    @Test
    void syncHandlesSuspendedInstallations() {
        onSync(installationJson("\"2026-12-01T00:00:00Z\""), "[]", "[]");
        sync.run();
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM github_installations WHERE installation_id = ? "
            + "AND suspended_at IS NOT NULL", Integer.class, installation));
        assertEquals(0, tokensIssued.get());
    }

    @Test
    void failedSyncChangesNothingAndDoesNotThrow() {
        onSync(installationJson("null"), "[" + repoJson() + "]", "[]");
        sync.run();
        onError("/installation/repositories?per_page=100&page=1", 500, Map.of());
        sync.run();
        onError("/app/installations?per_page=100&page=1", 500, Map.of());
        sync.run();
        assertTrue(repoActive());
    }
}
