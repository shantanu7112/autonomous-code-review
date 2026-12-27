package com.codereview.backend.github;

import com.codereview.backend.github.GithubWebhookPayload.Installation;
import com.codereview.backend.github.GithubWebhookPayload.Repo;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.web.client.RestClient;

/** GitHub calls made on behalf of a signed-in user, with that user's own token. */
public class GithubUserClient {

    private final RestClient http;

    record InstallationPage(List<Installation> installations) {}

    public GithubUserClient(RestClient.Builder builder, String apiUrl) {
        this.http = GithubClient.configure(builder.baseUrl(apiUrl));
    }

    /**
     * GitHub IDs of the repositories that both the user and our app can access.
     *
     * @throws GithubUnauthorizedException if the token has been revoked or has expired
     */
    public Set<Long> listRepositoryIds(String userToken) {
        List<Installation> installations = GithubClient.pages(page -> get(userToken,
            "/user/installations?per_page={size}&page={page}", InstallationPage.class,
            GithubClient.PAGE_SIZE, page).installations());
        return installations.stream()
            .filter(installation -> installation.suspendedAt() == null)
            .flatMap(installation -> GithubClient.pages(page -> get(userToken,
                "/user/installations/{id}/repositories?per_page={size}&page={page}", GithubClient.RepositoryPage.class,
                installation.id(), GithubClient.PAGE_SIZE, page).repositories()).stream())
            .map(Repo::id)
            .collect(Collectors.toSet());
    }

    private <T> T get(String token, String uri, Class<T> type, Object... variables) {
        return GithubClient.call(() ->
            http.get().uri(uri, variables).headers(h -> h.setBearerAuth(token)).retrieve().body(type));
    }
}
