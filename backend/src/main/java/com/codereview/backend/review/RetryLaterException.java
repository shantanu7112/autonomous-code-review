package com.codereview.backend.review;

import java.time.Duration;

/** A failure that should not be retried before the given delay, such as a rate limit. */
public class RetryLaterException extends RuntimeException {

    private final Duration delay;

    public RetryLaterException(String message, Duration delay) {
        super(message);
        this.delay = delay;
    }

    public Duration getDelay() {
        return delay;
    }
}
