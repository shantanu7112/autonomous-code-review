package com.codereview.backend.github;

import com.codereview.backend.dashboard.FileView;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PullRequestFileRepository extends JpaRepository<PullRequestFile, UUID> {

    List<PullRequestFile> findByPullRequestAndCommitShaOrderByFilePath(PullRequest pullRequest, String commitSha);

    @Modifying
    @Query("DELETE FROM PullRequestFile f WHERE f.pullRequest = :pullRequest AND f.commitSha = :commitSha")
    void deleteForCommit(PullRequest pullRequest, String commitSha);

    @Query("""
        SELECT new com.codereview.backend.dashboard.FileView(
            f.filePath, f.previousPath, f.status, f.additions, f.deletions)
        FROM PullRequestFile f
        WHERE f.pullRequest.id = :pullRequestId AND f.commitSha = :commitSha
        ORDER BY f.filePath""")
    List<FileView> findViews(UUID pullRequestId, String commitSha);
}
