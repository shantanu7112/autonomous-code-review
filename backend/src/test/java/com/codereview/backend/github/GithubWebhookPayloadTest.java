package com.codereview.backend.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class GithubWebhookPayloadTest {

    /** GitHub's pull request list has no "merged" field, and Jackson 3 rejects a missing primitive. */
    @Test
    void readsPullRequestWithoutMergedOrDraft() {
        GithubWebhookPayload.Pull pull = new ObjectMapper()
            .readValue("{\"number\": 7, \"state\": \"open\", \"unknown\": 1}", GithubWebhookPayload.Pull.class);

        assertEquals(7, pull.number());
        assertFalse(pull.isMerged());
        assertFalse(pull.isDraft());
    }
}
