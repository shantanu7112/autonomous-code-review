package com.codereview.backend.github;

import java.util.UUID;

/** What a review job needs to know to find its pull request on GitHub. */
public record ReviewTarget(UUID pullRequestId, String commitSha, int number, String fullName, long installationId) {}
