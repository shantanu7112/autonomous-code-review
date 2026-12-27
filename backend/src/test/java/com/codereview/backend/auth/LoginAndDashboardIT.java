package com.codereview.backend.auth;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codereview.backend.testutil.ContainerIntegrationTest;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;

/** Signs in through a fake GitHub and checks that each user sees only what GitHub lists for them. */
@AutoConfigureMockMvc
class LoginAndDashboardIT extends ContainerIntegrationTest {

    private static final AtomicInteger IDS = new AtomicInteger(1_500_000);
    private static final HttpServer GITHUB = startFakeGithub();
    private static volatile Set<Integer> visible = Set.of();
    private static volatile int apiStatus = 200;
    private static final AtomicInteger ACCESS_CHECKS = new AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private int repo;
    private UUID repositoryId;

    @DynamicPropertySource
    static void useFakeGithub(DynamicPropertyRegistry registry) {
        String url = "http://" + GITHUB.getAddress().getAddress().getHostAddress() + ":" + GITHUB.getAddress().getPort();
        registry.add("app.github.login.client-id", () -> "test-client");
        registry.add("app.github.login.client-secret", () -> "test-secret");
        registry.add("app.github.login.slug", () -> "test-app");
        registry.add("app.github.login.web-url", () -> url);
        registry.add("app.github.login.api-url", () -> url);
        registry.add("app.base-url", () -> "http://dashboard.test");
    }

    private static HttpServer startFakeGithub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                boolean signedIn = "Bearer user-token".equals(exchange.getRequestHeaders().getFirst("Authorization"));
                int status = 200;
                String body;
                if (path.equals("/login/oauth/access_token")) {
                    body = request.contains("code=good-code") ? """
                        {"access_token": "user-token", "token_type": "bearer", "expires_in": 28800,
                         "refresh_token": "r", "scope": ""}""" : "{\"error\": \"bad_verification_code\"}";
                } else if (!signedIn) {
                    status = 401;
                    body = "{}";
                } else if (path.equals("/user")) {
                    body = "{\"id\": 4242, \"login\": \"octocat\", \"name\": \"Octo Cat\", \"avatar_url\": \"https://a.test/x\"}";
                } else {
                    status = apiStatus;
                    if (path.equals("/user/installations")) {
                        ACCESS_CHECKS.incrementAndGet();
                        body = "{\"installations\": [{\"id\": 5}, {\"id\": 6, \"suspended_at\": \"2026-01-01T00:00:00Z\"}]}";
                    } else if (path.equals("/user/installations/5/repositories")) {
                        body = visible.stream().map(id -> "{\"id\": " + id + "}")
                            .collect(Collectors.joining(",", "{\"repositories\": [", "]}"));
                    } else {
                        status = 404;
                        body = "{}";
                    }
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @AfterAll
    static void stopFakeGithub() {
        GITHUB.stop(0);
    }

    @BeforeEach
    void addRepository() {
        apiStatus = 200;
        repo = IDS.incrementAndGet();
        repositoryId = addRepository(repo);
        visible = Set.of(repo);
    }

    private UUID addRepository(int id) {
        UUID installation = jdbc.queryForObject("INSERT INTO github_installations (installation_id, account_login) "
            + "VALUES (?, 'octo') RETURNING id", UUID.class, id);
        return jdbc.queryForObject("INSERT INTO repositories (installation_id, github_repo_id, full_name) "
            + "VALUES (?, ?, ?) RETURNING id", UUID.class, installation, id, "octo/r" + id);
    }

    private UUID addPull(UUID repository, int number, String state) {
        return jdbc.queryForObject("INSERT INTO pull_requests (repository_id, number, title, head_sha, state, github_updated_at) "
            + "VALUES (?, ?, 'T', 'new', ?, now() + ? * interval '1 minute') RETURNING id",
            UUID.class, repository, number, state, number);
    }

    private void addReview(UUID pull, String sha, String status) {
        jdbc.update("INSERT INTO review_sessions (pull_request_id, commit_sha, status, last_error) VALUES (?, ?, ?, 'internal')",
            pull, sha, status);
    }

    private MockHttpSession signIn() throws Exception {
        MvcResult start = mvc.perform(get("/api/v1/auth/login/github")).andExpect(status().is3xxRedirection()).andReturn();
        MockHttpSession session = (MockHttpSession) start.getRequest().getSession(false);
        mvc.perform(get("/api/v1/auth/callback/github").session(session)
                .param("code", "good-code").param("state", state(start)))
            .andExpect(redirectedUrl("http://dashboard.test/"));
        return session;
    }

    private static String state(MvcResult start) {
        String encoded = UriComponentsBuilder.fromUriString(start.getResponse().getRedirectedUrl()).build()
            .getQueryParams().getFirst("state");
        return java.net.URLDecoder.decode(encoded, StandardCharsets.UTF_8);
    }

    @Test
    void signInRecordsTheUserAndSignOutEndsTheSession() throws Exception {
        mvc.perform(get("/api/v1/auth/session"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loginEnabled").value(true))
            .andExpect(jsonPath("$.installUrl").value(org.hamcrest.Matchers.endsWith("/apps/test-app/installations/new")))
            .andExpect(jsonPath("$.user").isEmpty())
            .andExpect(cookie().exists("XSRF-TOKEN"));

        MockHttpSession session = signIn();
        signIn(); // a second sign-in must update the same user
        assertEquals("octocat", jdbc.queryForObject("SELECT github_login FROM users WHERE github_user_id = 4242", String.class));
        mvc.perform(get("/api/v1/auth/session").session(session))
            .andExpect(jsonPath("$.user.login").value("octocat"))
            .andExpect(jsonPath("$.user.name").value("Octo Cat"));

        mvc.perform(post("/api/v1/auth/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        assertTrue(session.isInvalid());
    }

    @Test
    void redirectGoesToTheConfiguredAddressWhateverTheHostHeaderSays() throws Exception {
        String url = mvc.perform(get("/api/v1/auth/login/github").header("Host", "evil.test"))
            .andReturn().getResponse().getRedirectedUrl();
        assertTrue(url.contains("redirect_uri=http://dashboard.test/api/v1/auth/callback/github"), url);
        assertFalse(url.contains("test-secret"));
    }

    @Test
    void failedOrForgedSignInIsRejected() throws Exception {
        MvcResult start = mvc.perform(get("/api/v1/auth/login/github")).andReturn();
        MockHttpSession session = (MockHttpSession) start.getRequest().getSession(false);
        mvc.perform(get("/api/v1/auth/callback/github").session(session).param("code", "good-code").param("state", "forged"))
            .andExpect(redirectedUrl("http://dashboard.test/?login=failed"));

        start = mvc.perform(get("/api/v1/auth/login/github")).andReturn();
        session = (MockHttpSession) start.getRequest().getSession(false);
        mvc.perform(get("/api/v1/auth/callback/github").session(session).param("code", "bad").param("state", state(start)))
            .andExpect(redirectedUrl("http://dashboard.test/?login=failed"));
        mvc.perform(get("/api/v1/repositories").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void everythingRequiresSignIn() throws Exception {
        for (String path : new String[] {"/repositories", "/pull-requests", "/pull-requests/" + UUID.randomUUID(), "/reviews"}) {
            mvc.perform(get("/api/v1" + path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void otherPeoplesRepositoriesAreInvisible() throws Exception {
        UUID hidden = addRepository(IDS.incrementAndGet());
        UUID hiddenPull = addPull(hidden, 1, "OPEN");
        addReview(hiddenPull, "new", "QUEUED");
        MockHttpSession session = signIn();

        mvc.perform(get("/api/v1/repositories").session(session))
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].fullName").value("octo/r" + repo))
            .andExpect(jsonPath("$[0].private").value(true));
        mvc.perform(get("/api/v1/pull-requests").session(session)).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/pull-requests").session(session).param("repositoryId", hidden.toString()))
            .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/pull-requests/" + hiddenPull).session(session)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/reviews").session(session)).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void userWithoutRepositoriesSeesEmptyLists() throws Exception {
        visible = Set.of();
        MockHttpSession session = signIn();
        mvc.perform(get("/api/v1/repositories").session(session)).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/v1/reviews").session(session)).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void listsFilterAndPage() throws Exception {
        for (int i = 1; i <= 26; i++) {
            addPull(repositoryId, i, i == 1 ? "CLOSED" : "OPEN");
        }
        MockHttpSession session = signIn();
        mvc.perform(get("/api/v1/repositories").session(session)).andExpect(jsonPath("$[0].openPullRequests").value(25));
        mvc.perform(get("/api/v1/pull-requests").session(session))
            .andExpect(jsonPath("$.total").value(26))
            .andExpect(jsonPath("$.totalPages").value(2))
            .andExpect(jsonPath("$.items", hasSize(25)))
            .andExpect(jsonPath("$.items[0].number").value(26));
        mvc.perform(get("/api/v1/pull-requests").session(session).param("page", "1"))
            .andExpect(jsonPath("$.items", hasSize(1)));
        mvc.perform(get("/api/v1/pull-requests").session(session)
                .param("state", "CLOSED").param("repositoryId", repositoryId.toString()))
            .andExpect(jsonPath("$.items[*].number", containsInAnyOrder(1)));
        mvc.perform(get("/api/v1/pull-requests").session(session).param("page", "-5")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/pull-requests").session(session).param("state", "bogus")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/pull-requests/not-a-uuid").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void detailShowsReviewsAndOnlyTheLatestCommitsFiles() throws Exception {
        UUID pull = addPull(repositoryId, 7, "OPEN");
        addReview(pull, "old", "SUPERSEDED");
        addReview(pull, "new", "COMPLETED");
        for (String sha : new String[] {"old", "new"}) {
            jdbc.update("INSERT INTO pull_request_files (pull_request_id, commit_sha, file_path, status, additions) "
                + "VALUES (?, ?, ?, 'ADDED', 3)", pull, sha, sha + ".java");
        }
        MockHttpSession session = signIn();
        String body = mvc.perform(get("/api/v1/pull-requests/" + pull).session(session))
            .andExpect(jsonPath("$.pullRequest.reviewStatus").value("COMPLETED"))
            .andExpect(jsonPath("$.reviews", hasSize(2)))
            .andExpect(jsonPath("$.files", hasSize(1)))
            .andExpect(jsonPath("$.files[0].path").value("new.java"))
            .andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("internal"), "stored errors may hold internal details");
        mvc.perform(get("/api/v1/reviews").session(session).param("status", "COMPLETED"))
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].number").value(7));
    }

    @Test
    void accessIsRememberedBrieflyThenCheckedAgain() throws Exception {
        MockHttpSession session = signIn();
        int before = ACCESS_CHECKS.get();
        mvc.perform(get("/api/v1/repositories").session(session));
        mvc.perform(get("/api/v1/reviews").session(session));
        assertEquals(before + 1, ACCESS_CHECKS.get());

        visible = Set.of(); // access removed on GitHub
        expireAccess(session);
        mvc.perform(get("/api/v1/repositories").session(session)).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void accessIsRefusedWhenGithubCannotConfirmIt() throws Exception {
        MockHttpSession session = signIn();
        mvc.perform(get("/api/v1/repositories").session(session)).andExpect(status().isOk());
        expireAccess(session);

        apiStatus = 502;
        mvc.perform(get("/api/v1/repositories").session(session)).andExpect(status().isServiceUnavailable());
        apiStatus = 401;
        mvc.perform(get("/api/v1/repositories").session(session)).andExpect(status().isUnauthorized());
        assertTrue(session.isInvalid());
    }

    private static void expireAccess(MockHttpSession session) {
        session.setAttribute(RepositoryAccess.class.getName(), new RepositoryAccess.Snapshot(
            new HashSet<>(), Instant.now().minus(RepositoryAccess.MAX_AGE).minusSeconds(1)));
    }
}
