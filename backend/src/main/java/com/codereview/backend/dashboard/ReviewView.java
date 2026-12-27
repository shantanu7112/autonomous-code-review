package com.codereview.backend.dashboard;

import com.codereview.backend.review.ReviewStatus;
import java.time.Instant;
import java.util.UUID;

public record ReviewView(
    UUID id,
    UUID pullRequestId,
    String repository,
    int number,
    String title,
    String commitSha,
    ReviewStatus status,
    int attempts,
    Instant nextAttemptAt,
    Instant createdAt,
    Instant startedAt,
    Instant finishedAt
) {}
