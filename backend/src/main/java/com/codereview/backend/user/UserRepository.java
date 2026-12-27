package com.codereview.backend.user;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByGithubUserId(Long githubUserId);

    @Modifying
    @Query(nativeQuery = true, value = """
        INSERT INTO users (github_user_id, github_login, display_name)
        VALUES (:githubUserId, :login, LEFT(:displayName, 120))
        ON CONFLICT (github_user_id) DO UPDATE
        SET github_login = EXCLUDED.github_login, display_name = EXCLUDED.display_name""")
    void upsertGithubUser(long githubUserId, String login, String displayName);
}
