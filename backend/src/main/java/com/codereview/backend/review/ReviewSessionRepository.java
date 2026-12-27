package com.codereview.backend.review;

import com.codereview.backend.github.PullRequest;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ReviewSessionRepository extends JpaRepository<ReviewSession, UUID> {

    Optional<ReviewSession> findByPullRequestAndCommitSha(PullRequest pullRequest, String commitSha);

    /** Cancels queued and running reviews of every commit except {@code currentSha}. */
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
        UPDATE ReviewSession s
        SET s.status = 'SUPERSEDED', s.finishedAt = :now, s.lockedBy = null, s.leaseExpiresAt = null
        WHERE s.pullRequest = :pullRequest AND s.commitSha <> :currentSha
            AND s.status IN ('QUEUED', 'RUNNING')""")
    int supersedeUnfinished(PullRequest pullRequest, String currentSha, Instant now);
}
