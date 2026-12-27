package com.codereview.backend.review;

import java.util.UUID;

/** A claimed job. The token is unique to the claim, so a worker that lost its lease cannot change the job. */
public record ReviewJob(UUID id, String token) {}
