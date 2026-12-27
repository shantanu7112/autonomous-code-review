package com.codereview.backend.github;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubRepositoryRepository extends JpaRepository<GithubRepository, UUID> {

    Optional<GithubRepository> findByGithubRepoId(Long githubRepoId);
}
