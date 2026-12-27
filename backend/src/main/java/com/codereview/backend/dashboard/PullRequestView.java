package com.codereview.backend.dashboard;

import com.codereview.backend.github.PullRequestState;
import com.codereview.backend.review.ReviewStatus;
import java.time.Instant;
import java.util.UUID;

/** {@code reviewStatus} is that of the latest commit, or null if it has no review. */
public record PullRequestView(
    UUID id,
    UUID repositoryId,
    String repository,
    int number,
    String title,
    String author,
    PullRequestState state,
    boolean draft,
    String headSha,
    String headRef,
    String baseRef,
    Instant updatedAt,
    ReviewStatus reviewStatus
) {}
