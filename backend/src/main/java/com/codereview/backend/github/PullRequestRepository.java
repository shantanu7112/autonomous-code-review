package com.codereview.backend.github;

import com.codereview.backend.dashboard.PullRequestView;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PullRequestRepository extends JpaRepository<PullRequest, UUID> {

    Optional<PullRequest> findByRepositoryAndNumber(GithubRepository repository, int number);

    @Query("""
        SELECT p.number FROM PullRequest p
        WHERE p.repository.githubRepoId = :githubRepoId AND p.state = 'OPEN'""")
    List<Integer> findOpenNumbers(long githubRepoId);

    /** A null filter matches everything. */
    @Query(value = """
        SELECT new com.codereview.backend.dashboard.PullRequestView(
            p.id, r.id, r.fullName, p.number, p.title, p.authorLogin, p.state, p.draft,
            p.headSha, p.headRef, p.baseRef, p.githubUpdatedAt, s.status)
        FROM PullRequest p JOIN p.repository r
        LEFT JOIN ReviewSession s ON s.pullRequest = p AND s.commitSha = p.headSha
        WHERE r.active = true AND r.githubRepoId IN :visible
            AND r.id = COALESCE(:repositoryId, r.id) AND p.state = COALESCE(:state, p.state)
        ORDER BY p.githubUpdatedAt DESC NULLS LAST, p.id""",
        countQuery = """
        SELECT COUNT(p) FROM PullRequest p JOIN p.repository r
        WHERE r.active = true AND r.githubRepoId IN :visible
            AND r.id = COALESCE(:repositoryId, r.id) AND p.state = COALESCE(:state, p.state)""")
    Page<PullRequestView> findViews(
        Collection<Long> visible, UUID repositoryId, PullRequestState state, Pageable pageable);

    @Query("""
        SELECT new com.codereview.backend.dashboard.PullRequestView(
            p.id, r.id, r.fullName, p.number, p.title, p.authorLogin, p.state, p.draft,
            p.headSha, p.headRef, p.baseRef, p.githubUpdatedAt, s.status)
        FROM PullRequest p JOIN p.repository r
        LEFT JOIN ReviewSession s ON s.pullRequest = p AND s.commitSha = p.headSha
        WHERE r.active = true AND r.githubRepoId IN :visible AND p.id = :id""")
    Optional<PullRequestView> findView(Collection<Long> visible, UUID id);
}
