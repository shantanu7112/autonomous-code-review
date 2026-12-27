package com.codereview.backend.github;

/** A correctly signed webhook whose content we cannot use. */
public class InvalidWebhookPayloadException extends RuntimeException {

    public InvalidWebhookPayloadException(String message) {
        super(message);
    }
}
