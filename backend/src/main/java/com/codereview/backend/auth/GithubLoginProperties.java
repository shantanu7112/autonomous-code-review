package com.codereview.backend.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param slug the app's name in GitHub URLs, used to link to its installation page
 */
@ConfigurationProperties("app.github.login")
public record GithubLoginProperties(
    String clientId,
    String clientSecret,
    String slug,
    @DefaultValue("https://github.com") String webUrl,
    @DefaultValue("https://api.github.com") String apiUrl
) {
    @Override
    public String toString() {
        return "GithubLoginProperties[clientId=" + clientId + "]"; // never the secret
    }
}
