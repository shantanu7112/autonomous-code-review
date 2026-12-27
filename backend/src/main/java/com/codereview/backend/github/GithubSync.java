package com.codereview.backend.github;

import com.codereview.backend.github.GithubWebhookPayload.Installation;
import com.codereview.backend.github.GithubWebhookPayload.Pull;
import com.codereview.backend.github.GithubWebhookPayload.Repo;
import com.codereview.backend.review.RetryLaterException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Compares our records with GitHub and applies what is missing. GitHub does not resend failed webhooks, so
 * without this, anything that happened while we were unreachable would be lost.
 */
public class GithubSync {

    private static final Logger log = LoggerFactory.getLogger(GithubSync.class);

    private final GithubClient github;
    private final WebhookIntakeService intake;
    private final GithubInstallationRepository installations;
    private final PullRequestRepository pullRequests;

    GithubSync(GithubClient github, WebhookIntakeService intake, GithubInstallationRepository installations,
            PullRequestRepository pullRequests) {
        this.github = github;
        this.intake = intake;
        this.installations = installations;
        this.pullRequests = pullRequests;
    }

    @Scheduled(initialDelayString = "PT5S", fixedDelayString = "${app.github.app.sync-interval:PT10M}")
    public void run() {
        try {
            List<Installation> current = github.listInstallations();
            for (Installation installation : current) {
                attempt("installation " + installation.id(), () -> syncInstallation(installation));
            }
            Set<Long> ids = current.stream().map(Installation::id).collect(Collectors.toSet());
            for (Long id : installations.findActiveInstallationIds()) {
                if (!ids.contains(id)) {
                    attempt("installation " + id, () -> removeIfUninstalled(id));
                }
            }
        } catch (RetryLaterException e) {
            log.warn("GitHub sync stopped until the next run: {}", e.getMessage());
        } catch (RuntimeException e) {
            log.warn("GitHub sync failed, will try again: {}", e.toString());
        }
    }

    private void syncInstallation(Installation installation) {
        if (installation.suspendedAt() != null) {
            intake.syncInstallation(installation, null);
            return;
        }
        List<Repo> repos = github.listRepositories(installation.id());
        if (!intake.syncInstallation(installation, repos)) {
            return;
        }
        for (Repo repo : repos) {
            attempt("repository " + repo.id(), () -> syncPullRequests(installation.id(), repo));
        }
    }

    private void syncPullRequests(long installationId, Repo repo) {
        List<Pull> open = github.listOpenPulls(installationId, repo.fullName());
        open.forEach(pull -> intake.syncPullRequest(installationId, pull));

        Set<Integer> numbers = open.stream().map(Pull::number).collect(Collectors.toSet());
        for (Integer number : pullRequests.findOpenNumbers(repo.id())) {
            if (!numbers.contains(number)) {
                intake.syncPullRequest(installationId, github.getPull(installationId, repo.fullName(), number));
            }
        }
    }

    /** Asks about this one installation, because it may have been added since the list was fetched. */
    private void removeIfUninstalled(long installationId) {
        try {
            github.getInstallation(installationId);
        } catch (GithubNotFoundException e) {
            intake.removeInstallation(installationId);
        }
    }

    /** One broken installation or repository must not stop the others, but a rate limit stops everything. */
    private static void attempt(String what, Runnable action) {
        try {
            action.run();
        } catch (RetryLaterException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("Could not sync {}: {}", what, e.toString());
        }
    }
}
