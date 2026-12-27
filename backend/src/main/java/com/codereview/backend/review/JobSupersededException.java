package com.codereview.backend.review;

/** The job's commit is no longer the one to review, so the job should end without a result. */
public class JobSupersededException extends RuntimeException {

    public JobSupersededException(String message) {
        super(message);
    }
}
