package com.codereview.backend.github;

import com.codereview.backend.github.GithubWebhookPayload.Account;
import com.codereview.backend.github.GithubWebhookPayload.Installation;
import com.codereview.backend.github.GithubWebhookPayload.Pull;
import com.codereview.backend.github.GithubWebhookPayload.Repo;
import com.codereview.backend.review.ReviewQueuedEvent;
import com.codereview.backend.review.ReviewSession;
import com.codereview.backend.review.ReviewSessionRepository;
import com.codereview.backend.review.ReviewStatus;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Applies a verified webhook to the database.
 *
 * <p>The delivery record, the GitHub state and the review job are written in one transaction, so a failure
 * leaves nothing behind and the same delivery can safely be sent again.
 *
 * <p>Every event locks its installation row first. That serializes events per installation, which keeps
 * concurrent webhooks from overwriting each other and gives all of them the same lock order.
 */
@Service
public class WebhookIntakeService {

    static final Set<String> SUPPORTED_EVENTS = Set.of("pull_request", "installation", "installation_repositories");

    /** Actions after which the pull request's current commit should have a review. */
    private static final Set<String> REVIEW_ACTIONS =
        Set.of("opened", "synchronize", "reopened", "ready_for_review");

    private final ObjectMapper objectMapper;
    private final WebhookDeliveryRepository deliveries;
    private final GithubInstallationRepository installations;
    private final GithubRepositoryRepository repositories;
    private final PullRequestRepository pullRequests;
    private final ReviewSessionRepository sessions;
    private final ApplicationEventPublisher events;

    public WebhookIntakeService(
            ObjectMapper objectMapper,
            WebhookDeliveryRepository deliveries,
            GithubInstallationRepository installations,
            GithubRepositoryRepository repositories,
            PullRequestRepository pullRequests,
            ReviewSessionRepository sessions,
            ApplicationEventPublisher events) {
        this.objectMapper = objectMapper;
        this.deliveries = deliveries;
        this.installations = installations;
        this.repositories = repositories;
        this.pullRequests = pullRequests;
        this.sessions = sessions;
        this.events = events;
    }

    @Transactional
    public WebhookResult receive(String deliveryId, String event, byte[] body) {
        GithubWebhookPayload payload = parse(body);
        String action = require(payload.action(), "action");

        // A concurrent copy of the same delivery waits here until the first one commits or rolls back.
        if (deliveries.insertIfAbsent(deliveryId, event, action) == 0) {
            return WebhookResult.DUPLICATE;
        }
        boolean applied = switch (event) {
            case "pull_request" -> applyPullRequest(deliveryId, payload);
            case "installation" -> applyInstallation(payload);
            case "installation_repositories" -> applyInstallationRepositories(payload);
            default -> false;
        };
        if (!applied) {
            return WebhookResult.IGNORED;
        }
        deliveries.markAccepted(deliveryId);
        return WebhookResult.ACCEPTED;
    }

    /**
     * Records an installation as GitHub's API reports it. {@code repos} is the complete list of repositories it
     * can access, or null if unknown. Returns false if the installation was already removed.
     */
    @Transactional
    public boolean syncInstallation(Installation current, List<Repo> repos) {
        GithubInstallation installation = lockInstallation(current, current.account());
        if (!installation.isActive()) {
            return false;
        }
        installation.setAccountLogin(current.account().login());
        installation.setAccountType(current.account().type());
        installation.setSuspendedAt(current.suspendedAt());
        if (repos != null) {
            repositories.deactivateAll(installation);
            grantAccess(installation, repos);
        }
        return true;
    }

    @Transactional
    public void removeInstallation(long installationId) {
        installations.lockByInstallationId(installationId).ifPresent(this::remove);
    }

    /** Records a pull request as GitHub's API reports it, and queues a review if its commit has none. */
    @Transactional
    public boolean syncPullRequest(long installationId, Pull pull) {
        Repo repo = require(require(pull.base(), "pull_request.base").repo(), "pull_request.base.repo");
        return applyPullRequest(null, new GithubWebhookPayload(
            "synchronize", new Installation(installationId, null, null), repo, pull, null, null, null));
    }

    private void remove(GithubInstallation installation) {
        installation.setActive(false);
        repositories.deactivateAll(installation);
    }

    private GithubWebhookPayload parse(byte[] body) {
        GithubWebhookPayload payload;
        try {
            payload = objectMapper.readValue(body, GithubWebhookPayload.class);
        } catch (JacksonException e) {
            throw new InvalidWebhookPayloadException("Payload is not valid JSON for this event");
        }
        return require(payload, "body");
    }

    private boolean applyInstallation(GithubWebhookPayload payload) {
        GithubInstallation installation = lockInstallation(payload.installation(), require(payload.installation(), "installation").account());
        switch (payload.action()) {
            case "deleted" -> {
                remove(installation);
                return true;
            }
            case "created", "suspend", "unsuspend" -> {
                // GitHub never reuses an installation ID, so anything after a delete arrived out of order.
                if (!installation.isActive()) {
                    return false;
                }
            }
            default -> {
                return false;
            }
        }
        switch (payload.action()) {
            case "suspend" -> installation.setSuspendedAt(
                Optional.ofNullable(payload.installation().suspendedAt()).orElseGet(Instant::now));
            case "unsuspend" -> installation.setSuspendedAt(null);
            default -> {
                Account account = payload.installation().account();
                installation.setAccountLogin(account.login());
                installation.setAccountType(account.type());
                grantAccess(installation, payload.repositories());
            }
        }
        return true;
    }

    private boolean applyInstallationRepositories(GithubWebhookPayload payload) {
        GithubInstallation installation = lockInstallation(payload.installation(), require(payload.installation(), "installation").account());
        if (!installation.isActive()) {
            return false;
        }
        grantAccess(installation, payload.repositoriesAdded());
        List<Long> removed = orEmpty(payload.repositoriesRemoved()).stream()
            .map(repo -> require(repo.id(), "repository.id")).toList();
        if (!removed.isEmpty()) {
            repositories.deactivate(installation, removed);
        }
        return true;
    }

    private void grantAccess(GithubInstallation installation, List<Repo> repos) {
        // A fixed order avoids deadlocks when a repository moves between two installations.
        orEmpty(repos).stream()
            .sorted(Comparator.comparing(repo -> require(repo.id(), "repository.id")))
            .forEach(repo -> repositories.upsertAccessible(
                installation.getId(), repo.id(), require(repo.fullName(), "repository.full_name"), repo.isPrivate()));
    }

    private boolean applyPullRequest(String deliveryId, GithubWebhookPayload payload) {
        Repo repo = require(payload.repository(), "repository");
        Pull pull = require(payload.pullRequest(), "pull_request");
        String headSha = require(require(pull.head(), "pull_request.head").sha(), "pull_request.head.sha");
        int number = require(pull.number(), "pull_request.number");
        PullRequestState state = state(pull);

        // This may be the first event we see, because GitHub does not guarantee delivery order.
        GithubInstallation installation = lockInstallation(payload.installation(), repo.owner());
        if (!installation.isActive() || installation.getSuspendedAt() != null) {
            return false;
        }

        long repoId = require(repo.id(), "repository.id");
        String fullName = require(repo.fullName(), "repository.full_name");
        repositories.insertIfAbsent(installation.getId(), repoId, fullName, repo.isPrivate());
        GithubRepository repository = repositories.lockByGithubRepoId(repoId).orElseThrow();
        if (!repository.getInstallation().getId().equals(installation.getId())) {
            // The app was reinstalled or the repository was transferred.
            repository.setInstallation(installation);
            repository.setActive(true);
        }
        if (!repository.isActive()) {
            return false;
        }

        PullRequest pr = pullRequests.findByRepositoryAndNumber(repository, number)
            .orElseGet(() -> new PullRequest(repository, number, headSha, state));
        if (pr.getGithubUpdatedAt() != null && pull.updatedAt() != null
                && pull.updatedAt().isBefore(pr.getGithubUpdatedAt())) {
            return false;
        }

        repository.setFullName(fullName);
        repository.setPrivateRepository(repo.isPrivate());
        repository.setDefaultBranch(repo.defaultBranch());
        pr.setTitle(pull.title());
        pr.setDescription(pull.body());
        pr.setAuthorLogin(pull.user() == null ? null : pull.user().login());
        pr.setHeadSha(headSha);
        pr.setHeadRef(pull.head().ref());
        pr.setBaseSha(pull.base() == null ? null : pull.base().sha());
        pr.setBaseRef(pull.base() == null ? null : pull.base().ref());
        pr.setDraft(pull.isDraft());
        pr.setState(state);
        pr.setGithubUpdatedAt(pull.updatedAt());
        pullRequests.saveAndFlush(pr);

        if (state != PullRequestState.OPEN) {
            sessions.supersedeUnfinished(pr, "", Instant.now());
            return true;
        }
        sessions.supersedeUnfinished(pr, headSha, Instant.now());
        if (REVIEW_ACTIONS.contains(payload.action()) && repository.isAutoReview()) {
            enqueueReview(pr, deliveryId);
        }
        return true;
    }

    private void enqueueReview(PullRequest pr, String deliveryId) {
        Optional<ReviewSession> existing = sessions.findByPullRequestAndCommitSha(pr, pr.getHeadSha());
        if (existing.isEmpty()) {
            sessions.save(new ReviewSession(pr, pr.getHeadSha(), deliveryId));
        } else if (existing.get().getStatus() == ReviewStatus.SUPERSEDED) {
            // The branch was reset to this commit, or the pull request was closed and reopened.
            sessions.requeue(existing.get().getId());
        } else {
            return;
        }
        events.publishEvent(new ReviewQueuedEvent());
    }

    /** Finds or creates the installation and holds its row lock until the transaction ends. */
    private GithubInstallation lockInstallation(Installation installation, Account account) {
        long id = require(require(installation, "installation").id(), "installation.id");
        installations.insertIfAbsent(id, require(require(account, "account").login(), "account.login"), account.type());
        return installations.lockByInstallationId(id).orElseThrow();
    }

    private static PullRequestState state(Pull pull) {
        return switch (require(pull.state(), "pull_request.state")) {
            case "open" -> PullRequestState.OPEN;
            case "closed" -> pull.isMerged() ? PullRequestState.MERGED : PullRequestState.CLOSED;
            default -> throw new InvalidWebhookPayloadException("Unknown pull_request.state");
        };
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static <T> T require(T value, String field) {
        if (value == null) {
            throw new InvalidWebhookPayloadException("Payload is missing " + field);
        }
        return value;
    }
}
