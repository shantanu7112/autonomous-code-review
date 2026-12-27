package com.codereview.backend.review;

import java.util.UUID;

/**
 * The work done for a review job. The worker stays off until a bean of this type exists.
 *
 * <p>A job can run more than once, for example after a crash, so implementations must be safe to repeat.
 * The thread is interrupted if the job is superseded or runs for too long.
 */
public interface ReviewProcessor {

    /** Any exception causes a retry, until the attempts run out. */
    void process(UUID reviewSessionId) throws Exception;
}
