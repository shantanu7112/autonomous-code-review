package com.codereview.backend.dashboard;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

public record RepositoryView(
    UUID id,
    String fullName,
    @JsonProperty("private") boolean privateRepository,
    String defaultBranch,
    boolean autoReview,
    long openPullRequests
) {}
