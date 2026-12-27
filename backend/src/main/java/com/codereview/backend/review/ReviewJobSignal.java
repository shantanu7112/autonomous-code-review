package com.codereview.backend.review;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Wakes a worker through Redis as soon as a job is queued. This only reduces delay: the jobs themselves are in
 * PostgreSQL, and workers also poll, so nothing is lost if Redis is down or loses its data.
 */
@Component
public class ReviewJobSignal {

    private static final Logger log = LoggerFactory.getLogger(ReviewJobSignal.class);
    private static final byte[] KEY = "review-jobs:wake".getBytes(StandardCharsets.UTF_8);
    private static final int MAX_PENDING = 100;
    /** Must stay below spring.data.redis.timeout, which also applies to blocking commands. */
    private static final int BLOCK_SECONDS = 1;

    private final RedisConnectionFactory redis;

    public ReviewJobSignal(RedisConnectionFactory redis) {
        this.redis = redis;
    }

    /** Runs after commit, so that a woken worker can see the job. */
    @TransactionalEventListener
    public void onQueued(ReviewQueuedEvent event) {
        try (RedisConnection connection = redis.getConnection()) {
            connection.listCommands().lPush(KEY, new byte[] {1});
            connection.listCommands().lTrim(KEY, 0, MAX_PENDING - 1);
        } catch (RuntimeException e) {
            log.warn("Could not signal review workers, they will find the job by polling: {}", e.getMessage());
        }
    }

    /** Returns after a signal or the timeout, or shortly after {@code keepWaiting} becomes false. */
    void await(Duration timeout, BooleanSupplier keepWaiting) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        try (RedisConnection connection = redis.getConnection()) {
            while (keepWaiting.getAsBoolean() && System.nanoTime() < deadline) {
                if (connection.listCommands().bLPop(BLOCK_SECONDS, KEY) != null) {
                    return;
                }
            }
        } catch (RuntimeException e) {
            log.debug("Redis is unavailable, polling instead: {}", e.getMessage());
            while (keepWaiting.getAsBoolean() && System.nanoTime() < deadline) {
                Thread.sleep(Math.min(200, timeout.toMillis()));
            }
        }
    }
}
