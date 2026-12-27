package com.codereview.backend.github;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;

/** The parts of GitHub's webhook payloads that we use. Which fields are present depends on the event. */
record GithubWebhookPayload(
    String action,
    Installation installation,
    Repo repository,
    @JsonProperty("pull_request") Pull pullRequest,
    List<Repo> repositories,
    @JsonProperty("repositories_added") List<Repo> repositoriesAdded,
    @JsonProperty("repositories_removed") List<Repo> repositoriesRemoved
) {
    record Installation(Long id, Account account, @JsonProperty("suspended_at") Instant suspendedAt) {}

    record Account(String login, String type) {}

    record Repo(
        Long id,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("private") Boolean privateRepository,
        @JsonProperty("default_branch") String defaultBranch,
        Account owner
    ) {
        /** Treats a repository as private unless GitHub says otherwise. */
        boolean isPrivate() {
            return !Boolean.FALSE.equals(privateRepository);
        }
    }

    record Pull(
        Integer number,
        String title,
        String body,
        String state,
        Boolean merged,
        Boolean draft,
        Account user,
        Ref head,
        Ref base,
        @JsonProperty("updated_at") Instant updatedAt
    ) {
        /** GitHub leaves this out when it lists pull requests. */
        boolean isMerged() {
            return Boolean.TRUE.equals(merged);
        }

        boolean isDraft() {
            return Boolean.TRUE.equals(draft);
        }
    }

    record Ref(String sha, String ref, Repo repo) {}
}
