package com.codereview.backend.auth;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@EnableConfigurationProperties(GithubLoginProperties.class)
public class AuthController {

    private final boolean loginEnabled;
    private final String installUrl;

    /** {@code user} is null when signed out; {@code installUrl} is null when the app's slug is not configured. */
    public record SessionView(boolean loginEnabled, String installUrl, UserView user) {}

    public record UserView(String login, String name, String avatarUrl) {}

    public AuthController(ObjectProvider<ClientRegistrationRepository> registrations, GithubLoginProperties properties) {
        this.loginEnabled = registrations.getIfAvailable() != null;
        this.installUrl = properties.slug() == null || properties.slug().isBlank() ? null
            : properties.webUrl() + "/apps/" + properties.slug().trim() + "/installations/new";
    }

    /** Public, so the dashboard can tell whether to offer sign-in. */
    @GetMapping("/session")
    public SessionView session(@AuthenticationPrincipal OAuth2User user) {
        return new SessionView(loginEnabled, installUrl, user == null ? null
            : new UserView(user.getAttribute("login"), user.getAttribute("name"), user.getAttribute("avatar_url")));
    }
}
