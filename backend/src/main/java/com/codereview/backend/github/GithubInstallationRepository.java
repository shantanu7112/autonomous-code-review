package com.codereview.backend.github;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface GithubInstallationRepository extends JpaRepository<GithubInstallation, UUID> {

    Optional<GithubInstallation> findByInstallationId(Long installationId);

    @Modifying
    @Query(nativeQuery = true, value = """
        INSERT INTO github_installations (installation_id, account_login, account_type)
        VALUES (:installationId, :accountLogin, :accountType)
        ON CONFLICT (installation_id) DO NOTHING""")
    void insertIfAbsent(long installationId, String accountLogin, String accountType);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM GithubInstallation i WHERE i.installationId = :installationId")
    Optional<GithubInstallation> lockByInstallationId(long installationId);

    @Query("SELECT i.installationId FROM GithubInstallation i WHERE i.active = true")
    List<Long> findActiveInstallationIds();
}
