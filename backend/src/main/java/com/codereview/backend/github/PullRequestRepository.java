package com.codereview.backend.github;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PullRequestRepository extends JpaRepository<PullRequest, UUID> {

    Optional<PullRequest> findByRepositoryAndNumber(GithubRepository repository, int number);

    @Query("""
        SELECT p.number FROM PullRequest p
        WHERE p.repository.githubRepoId = :githubRepoId AND p.state = 'OPEN'""")
    List<Integer> findOpenNumbers(long githubRepoId);
}
