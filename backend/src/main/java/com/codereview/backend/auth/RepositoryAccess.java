package com.codereview.backend.auth;

import com.codereview.backend.github.GithubUnauthorizedException;
import com.codereview.backend.github.GithubUserClient;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;

/**
 * Decides which repositories the signed-in user may see. GitHub is the authority: the answer is what GitHub lists
 * for this user, remembered in the session for a few minutes. If GitHub cannot be asked, access is refused.
 */
@Component
public class RepositoryAccess {

    static final Duration MAX_AGE = Duration.ofMinutes(5);
    private static final Logger log = LoggerFactory.getLogger(RepositoryAccess.class);
    private static final String ATTRIBUTE = RepositoryAccess.class.getName();

    private final ObjectProvider<OAuth2AuthorizedClientManager> clients;
    private final ObjectProvider<GithubUserClient> github;

    record Snapshot(HashSet<Long> repositoryIds, Instant fetchedAt) implements Serializable {}

    public RepositoryAccess(ObjectProvider<OAuth2AuthorizedClientManager> clients,
            ObjectProvider<GithubUserClient> github) {
        this.clients = clients;
        this.github = github;
    }

    /** GitHub IDs of the repositories the current user may see. */
    public Set<Long> visibleRepositories(HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession();
        synchronized (WebUtils.getSessionMutex(session)) { // the dashboard sends several requests at once
            if (session.getAttribute(ATTRIBUTE) instanceof Snapshot snapshot
                    && Instant.now().isBefore(snapshot.fetchedAt().plus(MAX_AGE))) {
                return snapshot.repositoryIds();
            }
            HashSet<Long> ids = fetch(request, response, session);
            session.setAttribute(ATTRIBUTE, new Snapshot(ids, Instant.now()));
            return ids;
        }
    }

    private HashSet<Long> fetch(HttpServletRequest request, HttpServletResponse response, HttpSession session) {
        Authentication user = SecurityContextHolder.getContext().getAuthentication();
        try {
            OAuth2AuthorizedClient client = clients.getObject().authorize(
                OAuth2AuthorizeRequest.withClientRegistrationId(GithubLoginConfig.REGISTRATION_ID).principal(user)
                    .attribute(HttpServletRequest.class.getName(), request)
                    .attribute(HttpServletResponse.class.getName(), response).build());
            if (client == null) {
                throw new GithubUnauthorizedException();
            }
            return new HashSet<>(github.getObject().listRepositoryIds(client.getAccessToken().getTokenValue()));
        } catch (GithubUnauthorizedException | OAuth2AuthorizationException e) {
            // Access was revoked, or the token expired and could not be renewed.
            session.invalidate();
            SecurityContextHolder.clearContext();
            throw new CredentialsExpiredException("GitHub sign-in has expired");
        } catch (RuntimeException e) {
            log.warn("Could not check repository access: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "GitHub is not reachable right now. Try again shortly.");
        }
    }
}
