package com.codereview.backend.github;

import com.codereview.backend.github.GithubWebhookPayload.Installation;
import com.codereview.backend.github.GithubWebhookPayload.Pull;
import com.codereview.backend.github.GithubWebhookPayload.Repo;
import com.codereview.backend.review.RetryLaterException;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** The GitHub REST calls we need, authenticated as our GitHub App. */
public class GithubClient {

    static final int PAGE_SIZE = 100;
    /** GitHub lists at most 3000 files of a pull request. */
    private static final int MAX_PAGES = 100;
    private static final Duration DEFAULT_RATE_LIMIT_DELAY = Duration.ofMinutes(1);

    private final RestClient http;
    private final GithubAppJwt jwt;
    private final Map<Long, Token> tokens = new ConcurrentHashMap<>();

    record Token(String token, @JsonProperty("expires_at") Instant expiresAt) {}

    record RepositoryPage(List<Repo> repositories) {}

    record ChangedFile(
        String filename,
        @JsonProperty("previous_filename") String previousFilename,
        String status,
        int additions,
        int deletions,
        String patch
    ) {}

    GithubClient(RestClient.Builder builder, GithubAppJwt jwt) {
        this.http = configure(builder);
        this.jwt = jwt;
    }

    static RestClient configure(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(Duration.ofSeconds(5));
        http.setReadTimeout(Duration.ofSeconds(20));
        return builder.requestFactory(http)
            .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
            .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
            .defaultHeader(HttpHeaders.USER_AGENT, "autonomous-code-review")
            .build();
    }

    List<Installation> listInstallations() {
        return pages(page -> List.of(call(() -> asApp("/app/installations?per_page={size}&page={page}",
            Installation[].class, PAGE_SIZE, page))));
    }

    /** Throws {@link GithubNotFoundException} if the app is no longer installed there. */
    Installation getInstallation(long installationId) {
        return call(() -> asApp("/app/installations/{id}", Installation.class, installationId));
    }

    List<Repo> listRepositories(long installationId) {
        return pages(page -> get(installationId, "/installation/repositories?per_page={size}&page={page}",
            RepositoryPage.class, PAGE_SIZE, page).repositories());
    }

    List<Pull> listOpenPulls(long installationId, String fullName) {
        String[] name = split(fullName);
        return pages(page -> List.of(get(installationId,
            "/repos/{owner}/{repo}/pulls?state=open&per_page={size}&page={page}",
            Pull[].class, name[0], name[1], PAGE_SIZE, page)));
    }

    Pull getPull(long installationId, String fullName, int number) {
        String[] name = split(fullName);
        return get(installationId, "/repos/{owner}/{repo}/pulls/{number}", Pull.class, name[0], name[1], number);
    }

    List<ChangedFile> listFiles(long installationId, String fullName, int number) {
        String[] name = split(fullName);
        return pages(page -> List.of(get(installationId,
            "/repos/{owner}/{repo}/pulls/{number}/files?per_page={size}&page={page}",
            ChangedFile[].class, name[0], name[1], number, PAGE_SIZE, page)));
    }

    private <T> T asApp(String uri, Class<T> type, Object... variables) {
        return http.get().uri(uri, variables).headers(h -> h.setBearerAuth(jwt.create())).retrieve().body(type);
    }

    private <T> T get(long installationId, String uri, Class<T> type, Object... variables) {
        return call(() -> {
            String token = token(installationId);
            try {
                return http.get().uri(uri, variables).headers(h -> h.setBearerAuth(token)).retrieve().body(type);
            } catch (RestClientResponseException e) {
                if (e.getStatusCode().value() == 401) {
                    tokens.remove(installationId); // revoked early; the retry will fetch a new one
                }
                throw e;
            }
        });
    }

    /** Installation tokens last an hour, so they are reused until shortly before they expire. */
    private String token(long installationId) {
        return tokens.compute(installationId, (id, current) -> {
            if (current != null && Instant.now().isBefore(current.expiresAt().minusSeconds(300))) {
                return current;
            }
            return http.method(HttpMethod.POST).uri("/app/installations/{id}/access_tokens", id)
                .headers(h -> h.setBearerAuth(jwt.create())).retrieve().body(Token.class);
        }).token();
    }

    static <T> T call(Supplier<T> request) {
        try {
            T body = request.get();
            if (body == null) {
                throw new IllegalStateException("GitHub returned an empty response");
            }
            return body;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            HttpHeaders headers = e.getResponseHeaders() == null ? new HttpHeaders() : e.getResponseHeaders();
            if (status == 404 || status == 410) {
                throw new GithubNotFoundException("GitHub returned " + status + ": not found, or access was removed");
            }
            if (status == 429 || (status == 403 && (headers.containsHeader(HttpHeaders.RETRY_AFTER)
                    || "0".equals(headers.getFirst("X-RateLimit-Remaining"))))) {
                throw new RetryLaterException("GitHub rate limit reached", rateLimitDelay(headers));
            }
            if (status == 401) {
                throw new GithubUnauthorizedException();
            }
            // The body and URL are left out: they may hold private repository details.
            throw new IllegalStateException("GitHub returned " + status);
        }
    }

    private static Duration rateLimitDelay(HttpHeaders headers) {
        try {
            String retryAfter = headers.getFirst(HttpHeaders.RETRY_AFTER);
            if (retryAfter != null) {
                return Duration.ofSeconds(Math.clamp(Long.parseLong(retryAfter), 1, 3600));
            }
            String reset = headers.getFirst("X-RateLimit-Reset");
            if (reset != null) {
                long seconds = Long.parseLong(reset) - Instant.now().getEpochSecond();
                return Duration.ofSeconds(Math.clamp(seconds + 1, 1, 3600));
            }
        } catch (NumberFormatException e) {
            // fall through
        }
        return DEFAULT_RATE_LIMIT_DELAY;
    }

    static <T> List<T> pages(IntFunction<List<T>> fetch) {
        List<T> all = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            List<T> items = fetch.apply(page);
            all.addAll(items);
            if (items.size() < PAGE_SIZE) {
                return all;
            }
        }
        // A partial list must not be mistaken for a complete one.
        throw new IllegalStateException("GitHub returned more than " + MAX_PAGES + " pages");
    }

    private static String[] split(String fullName) {
        String[] parts = fullName.split("/", -1);
        if (parts.length != 2) {
            throw new IllegalArgumentException("Not a repository name");
        }
        return parts;
    }
}
