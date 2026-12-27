package com.codereview.backend.auth;

import com.codereview.backend.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Records the user after sign-in and returns the browser to the dashboard. */
@Component
public class GithubLoginHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

    private static final Logger log = LoggerFactory.getLogger(GithubLoginHandler.class);

    private final UserRepository users;
    private final String baseUrl;

    public GithubLoginHandler(UserRepository users, @Value("${app.base-url}") String baseUrl) {
        this.users = users;
        this.baseUrl = baseUrl;
    }

    @Override
    @Transactional
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) throws IOException {
        OAuth2User user = (OAuth2User) authentication.getPrincipal();
        users.upsertGithubUser(((Number) user.getAttribute("id")).longValue(), user.getAttribute("login"),
            user.getAttribute("name"));
        response.sendRedirect(baseUrl + "/");
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        log.warn("GitHub sign-in failed: {}", exception.getMessage());
        response.sendRedirect(baseUrl + "/?login=failed");
    }
}
