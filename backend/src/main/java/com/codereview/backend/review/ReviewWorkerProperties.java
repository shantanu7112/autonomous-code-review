package com.codereview.backend.review;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param concurrency  jobs run at once by this instance
 * @param pollInterval how often to check the database when Redis sends no wake-up
 * @param lease        how long after a worker's last heartbeat its job is considered abandoned
 * @param maxRuntime   when to interrupt a job that is still running
 * @param maxAttempts  runs allowed before a job is marked FAILED
 * @param retryDelay   wait before the first retry; doubles each time
 * @param maxRetryDelay upper limit for that wait
 */
@ConfigurationProperties("app.review.worker")
public record ReviewWorkerProperties(
    @DefaultValue("2") int concurrency,
    @DefaultValue("5s") Duration pollInterval,
    @DefaultValue("60s") Duration lease,
    @DefaultValue("10m") Duration maxRuntime,
    @DefaultValue("5") int maxAttempts,
    @DefaultValue("30s") Duration retryDelay,
    @DefaultValue("15m") Duration maxRetryDelay
) {
    public ReviewWorkerProperties {
        if (concurrency < 1 || maxAttempts < 1) {
            throw new IllegalArgumentException("app.review.worker concurrency and max-attempts must be at least 1");
        }
        if (!pollInterval.isPositive() || !lease.isPositive() || !maxRuntime.isPositive()) {
            throw new IllegalArgumentException("app.review.worker poll-interval, lease and max-runtime must be positive");
        }
    }
}
