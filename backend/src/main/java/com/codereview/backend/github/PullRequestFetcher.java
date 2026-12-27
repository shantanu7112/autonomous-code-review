package com.codereview.backend.github;

import com.codereview.backend.github.GithubClient.ChangedFile;
import com.codereview.backend.github.GithubWebhookPayload.Pull;
import com.codereview.backend.review.JobSupersededException;
import com.codereview.backend.review.ReviewProcessor;
import com.codereview.backend.review.ReviewSessionRepository;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/** Loads the files changed by a pull request. The AI review will build on this in Phase 3. */
public class PullRequestFetcher implements ReviewProcessor {

    private static final Logger log = LoggerFactory.getLogger(PullRequestFetcher.class);
    private static final int GITHUB_FILE_LIMIT = 3000;

    private final GithubClient github;
    private final WebhookIntakeService intake;
    private final ReviewSessionRepository sessions;
    private final PullRequestRepository pullRequests;
    private final PullRequestFileRepository files;
    private final TransactionTemplate transactions;

    PullRequestFetcher(GithubClient github, WebhookIntakeService intake, ReviewSessionRepository sessions,
            PullRequestRepository pullRequests, PullRequestFileRepository files, TransactionTemplate transactions) {
        this.github = github;
        this.intake = intake;
        this.sessions = sessions;
        this.pullRequests = pullRequests;
        this.files = files;
        this.transactions = transactions;
    }

    @Override
    public void process(UUID reviewSessionId) {
        ReviewTarget target = sessions.findTarget(reviewSessionId).orElseThrow();
        requireCurrent(target);
        List<ChangedFile> changed = github.listFiles(target.installationId(), target.fullName(), target.number());
        // GitHub lists the files of the latest commit, whichever that is, so check that it did not just change.
        requireCurrent(target);
        if (changed.size() >= GITHUB_FILE_LIMIT) {
            log.warn("Review {} covers only the first {} files, the most GitHub lists", reviewSessionId, changed.size());
        }

        transactions.executeWithoutResult(status -> {
            PullRequest pr = pullRequests.getReferenceById(target.pullRequestId());
            files.deleteForCommit(pr, target.commitSha()); // left by an earlier attempt
            files.saveAll(changed.stream().map(file -> toEntity(pr, target.commitSha(), file)).toList());
        });
    }

    private void requireCurrent(ReviewTarget target) {
        Pull pull = github.getPull(target.installationId(), target.fullName(), target.number());
        if (!"open".equals(pull.state()) || !target.commitSha().equals(pull.head().sha())) {
            // We may have missed the webhook, so record the new state, which also queues any newer commit.
            intake.syncPullRequest(target.installationId(), pull);
            throw new JobSupersededException("The pull request was closed or has a newer commit");
        }
    }

    private static PullRequestFile toEntity(PullRequest pr, String sha, ChangedFile file) {
        PullRequestFile entity = new PullRequestFile(pr, sha, file.filename(),
            FileChangeStatus.valueOf(file.status().toUpperCase(Locale.ROOT)));
        entity.setPreviousPath(file.previousFilename());
        entity.setAdditions(file.additions());
        entity.setDeletions(file.deletions());
        entity.setPatch(file.patch() == null ? null : file.patch().replace("\0", "")); // PostgreSQL rejects NUL
        return entity;
    }
}
