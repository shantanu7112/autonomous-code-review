package com.codereview.backend.github;

import com.codereview.backend.dashboard.RepositoryView;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface GithubRepositoryRepository extends JpaRepository<GithubRepository, UUID> {

    Optional<GithubRepository> findByGithubRepoId(Long githubRepoId);

    @Modifying
    @Query(nativeQuery = true, value = """
        INSERT INTO repositories (installation_id, github_repo_id, full_name, private)
        VALUES (:installationId, :githubRepoId, :fullName, :privateRepository)
        ON CONFLICT (github_repo_id) DO NOTHING""")
    void insertIfAbsent(UUID installationId, long githubRepoId, String fullName, boolean privateRepository);

    /** Records that an installation can access a repository, taking it over from an earlier installation. */
    @Modifying
    @Query(nativeQuery = true, value = """
        INSERT INTO repositories (installation_id, github_repo_id, full_name, private)
        VALUES (:installationId, :githubRepoId, :fullName, :privateRepository)
        ON CONFLICT (github_repo_id) DO UPDATE
        SET installation_id = EXCLUDED.installation_id, full_name = EXCLUDED.full_name,
            private = EXCLUDED.private, active = TRUE""")
    void upsertAccessible(UUID installationId, long githubRepoId, String fullName, boolean privateRepository);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM GithubRepository r WHERE r.githubRepoId = :githubRepoId")
    Optional<GithubRepository> lockByGithubRepoId(long githubRepoId);

    @Modifying
    @Query("UPDATE GithubRepository r SET r.active = false WHERE r.installation = :installation")
    void deactivateAll(GithubInstallation installation);

    @Modifying
    @Query("""
        UPDATE GithubRepository r SET r.active = false
        WHERE r.installation = :installation AND r.githubRepoId IN :githubRepoIds""")
    void deactivate(GithubInstallation installation, Collection<Long> githubRepoIds);

    @Query("""
        SELECT new com.codereview.backend.dashboard.RepositoryView(
            r.id, r.fullName, r.privateRepository, r.defaultBranch, r.autoReview,
            (SELECT COUNT(p) FROM PullRequest p WHERE p.repository = r AND p.state = 'OPEN'))
        FROM GithubRepository r
        WHERE r.active = true AND r.githubRepoId IN :visible
        ORDER BY r.fullName""")
    List<RepositoryView> findViews(Collection<Long> visible);
}
