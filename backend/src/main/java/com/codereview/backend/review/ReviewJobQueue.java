package com.codereview.backend.review;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The durable job queue, stored in review_sessions. All timing uses the database clock. */
@Service
@EnableConfigurationProperties(ReviewWorkerProperties.class)
public class ReviewJobQueue {

    private static final int MAX_ERROR_LENGTH = 1000;

    private final ReviewSessionRepository sessions;
    private final ReviewWorkerProperties properties;

    public ReviewJobQueue(ReviewSessionRepository sessions, ReviewWorkerProperties properties) {
        this.sessions = sessions;
        this.properties = properties;
    }

    /** Takes the job that has been due longest. Concurrent callers never receive the same job. */
    @Transactional
    public Optional<ReviewJob> claim(String worker) {
        return sessions.lockNextDue().map(id -> {
            String token = worker + ":" + UUID.randomUUID();
            sessions.markRunning(id, token, seconds(properties.lease()));
            return new ReviewJob(id, token);
        });
    }

    /** Returns false if the job no longer belongs to this claim. */
    @Transactional
    public boolean renew(ReviewJob job) {
        return sessions.renewLease(job.id(), job.token(), seconds(properties.lease())) == 1;
    }

    /** Returns false, changing nothing, if the job no longer belongs to this claim. */
    @Transactional
    public boolean complete(ReviewJob job) {
        return sessions.markCompleted(job.id(), job.token()) == 1;
    }

    /** Schedules a retry, or marks the job FAILED if none are left. Returns false if the claim was lost. */
    @Transactional
    public boolean fail(ReviewJob job, Throwable cause) {
        int maxAttempts = cause instanceof PermanentJobException ? 1 : properties.maxAttempts();
        Duration minDelay = cause instanceof RetryLaterException later ? later.getDelay() : Duration.ZERO;
        String error = String.valueOf(cause).replace("\0", "");
        if (error.length() > MAX_ERROR_LENGTH) {
            error = error.substring(0, MAX_ERROR_LENGTH);
        }
        return sessions.retryOrFail(job.id(), job.token(), error, maxAttempts,
            seconds(properties.retryDelay()), seconds(properties.maxRetryDelay()), seconds(minDelay)) == 1;
    }

    /** Ends a job whose commit is out of date. Returns false if that was already recorded. */
    @Transactional
    public boolean supersede(ReviewJob job) {
        return sessions.markSuperseded(job.id(), job.token()) == 1;
    }

    /** Requeues jobs whose worker stopped sending heartbeats. */
    @Transactional
    public int recoverAbandoned() {
        return sessions.recoverAbandoned(properties.maxAttempts());
    }

    private static double seconds(Duration duration) {
        return duration.toMillis() / 1000.0;
    }
}
