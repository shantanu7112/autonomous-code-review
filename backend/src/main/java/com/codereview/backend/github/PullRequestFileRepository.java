package com.codereview.backend.github;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PullRequestFileRepository extends JpaRepository<PullRequestFile, UUID> {

    List<PullRequestFile> findByPullRequestAndCommitShaOrderByFilePath(PullRequest pullRequest, String commitSha);
}
