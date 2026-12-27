package com.codereview.backend.review;

/** A failure that retrying cannot fix. */
public class PermanentJobException extends RuntimeException {

    public PermanentJobException(String message) {
        super(message);
    }
}
