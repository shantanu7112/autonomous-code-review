package com.codereview.backend.review;

import com.codereview.backend.github.PullRequest;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReviewSessionRepository extends JpaRepository<ReviewSession, UUID> {

    Optional<ReviewSession> findByPullRequestAndCommitSha(PullRequest pullRequest, String commitSha);
}
