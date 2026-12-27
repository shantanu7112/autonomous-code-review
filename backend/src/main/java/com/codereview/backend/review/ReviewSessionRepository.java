package com.codereview.backend.review;

import com.codereview.backend.dashboard.ReviewView;
import com.codereview.backend.github.PullRequest;
import com.codereview.backend.github.ReviewTarget;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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

    /** Starts a superseded review over, as if its commit had just been submitted. */
    @Modifying
    @Query(nativeQuery = true, value = """
        UPDATE review_sessions
        SET status = 'QUEUED', attempts = 0, next_attempt_at = now(), last_error = NULL,
            started_at = NULL, finished_at = NULL
        WHERE id = :id AND status = 'SUPERSEDED'""")
    int requeue(UUID id);

    @Query(nativeQuery = true, value = """
        SELECT id FROM review_sessions
        WHERE status = 'QUEUED' AND next_attempt_at <= now()
        ORDER BY next_attempt_at LIMIT 1
        FOR UPDATE SKIP LOCKED""")
    Optional<UUID> lockNextDue();

    @Modifying
    @Query(nativeQuery = true, value = """
        UPDATE review_sessions
        SET status = 'RUNNING', attempts = attempts + 1, locked_by = :token, started_at = now(),
            lease_expires_at = now() + :leaseSeconds * INTERVAL '1 second'
        WHERE id = :id""")
    int markRunning(UUID id, String token, double leaseSeconds);

    @Modifying
    @Query(nativeQuery = true, value = """
        UPDATE review_sessions SET lease_expires_at = now() + :leaseSeconds * INTERVAL '1 second'
        WHERE id = :id AND locked_by = :token AND status = 'RUNNING'""")
    int renewLease(UUID id, String token, double leaseSeconds);

    @Modifying
    @Query(nativeQuery = true, value = """
        UPDATE review_sessions
        SET status = 'COMPLETED', finished_at = now(), last_error = NULL, locked_by = NULL, lease_expires_at = NULL
        WHERE id = :id AND locked_by = :token AND status = 'RUNNING'""")
    int markCompleted(UUID id, String token);

    @Modifying
    @Query(nativeQuery = true, value = """
        UPDATE review_sessions
        SET status = CASE WHEN attempts >= :maxAttempts THEN 'FAILED' ELSE 'QUEUED' END,
            finished_at = CASE WHEN attempts >= :maxAttempts THEN now() END,
            next_attempt_at = now()
                + GREATEST(:minDelaySeconds, LEAST(:delaySeconds * power(2, attempts - 1), :maxDelaySeconds)) * INTERVAL '1 second',
            last_error = :error, locked_by = NULL, lease_expires_at = NULL
        WHERE id = :id AND locked_by = :token AND status = 'RUNNING'""")
    int retryOrFail(UUID id, String token, String error, int maxAttempts, double delaySeconds, double maxDelaySeconds,
        double minDelaySeconds);

    @Modifying
    @Query(nativeQuery = true, value = """
        UPDATE review_sessions
        SET status = CASE WHEN attempts >= :maxAttempts THEN 'FAILED' ELSE 'QUEUED' END,
            finished_at = CASE WHEN attempts >= :maxAttempts THEN now() END,
            next_attempt_at = now(), last_error = 'Worker stopped responding',
            locked_by = NULL, lease_expires_at = NULL
        WHERE status = 'RUNNING' AND lease_expires_at < now()""")
    int recoverAbandoned(int maxAttempts);

    @Query("""
        SELECT new com.codereview.backend.github.ReviewTarget(p.id, s.commitSha, p.number, r.fullName, i.installationId)
        FROM ReviewSession s JOIN s.pullRequest p JOIN p.repository r JOIN r.installation i
        WHERE s.id = :id""")
    Optional<ReviewTarget> findTarget(UUID id);

    @Modifying
    @Query(nativeQuery = true, value = """
        UPDATE review_sessions
        SET status = 'SUPERSEDED', finished_at = now(), locked_by = NULL, lease_expires_at = NULL
        WHERE id = :id AND locked_by = :token AND status = 'RUNNING'""")
    int markSuperseded(UUID id, String token);

    /** A null status matches everything. */
    @Query(value = """
        SELECT new com.codereview.backend.dashboard.ReviewView(
            s.id, p.id, r.fullName, p.number, p.title, s.commitSha, s.status, s.attempts,
            s.nextAttemptAt, s.createdAt, s.startedAt, s.finishedAt)
        FROM ReviewSession s JOIN s.pullRequest p JOIN p.repository r
        WHERE r.active = true AND r.githubRepoId IN :visible AND s.status = COALESCE(:status, s.status)
        ORDER BY s.createdAt DESC, s.id""",
        countQuery = """
        SELECT COUNT(s) FROM ReviewSession s JOIN s.pullRequest p JOIN p.repository r
        WHERE r.active = true AND r.githubRepoId IN :visible AND s.status = COALESCE(:status, s.status)""")
    Page<ReviewView> findViews(Collection<Long> visible, ReviewStatus status, Pageable pageable);

    @Query("""
        SELECT new com.codereview.backend.dashboard.ReviewView(
            s.id, p.id, r.fullName, p.number, p.title, s.commitSha, s.status, s.attempts,
            s.nextAttemptAt, s.createdAt, s.startedAt, s.finishedAt)
        FROM ReviewSession s JOIN s.pullRequest p JOIN p.repository r
        WHERE p.id = :pullRequestId
        ORDER BY s.createdAt DESC, s.id""")
    List<ReviewView> findViewsForPullRequest(UUID pullRequestId);
}
