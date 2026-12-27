package com.codereview.backend.github;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubInstallationRepository extends JpaRepository<GithubInstallation, UUID> {

    Optional<GithubInstallation> findByInstallationId(Long installationId);
}
