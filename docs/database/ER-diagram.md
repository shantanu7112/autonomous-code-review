# Database Entity-Relationship (ER) Model & Schema Specification

This document details the relational data model for the **Autonomous AI Code Review & Repair System**, derived from Flyway migrations `V1__init_schema.sql` (16 tables), `V2__updated_at_trigger.sql` , `V3__github_integration.sql` (2 more tables) and `V4__keep_installations_when_owner_is_deleted.sql`.

---

## 1. Mermaid Entity-Relationship Diagram

```mermaid
erDiagram
    ROLES ||--o{ USER_ROLES : assigns
    USERS ||--o{ USER_ROLES : has
    USERS |o--o{ GITHUB_INSTALLATIONS : owns
    USERS ||--o{ AUDIT_LOGS : performs
    GITHUB_INSTALLATIONS ||--o{ REPOSITORIES : provides
    REPOSITORIES ||--o{ PULL_REQUESTS : contains
    PULL_REQUESTS ||--o{ PULL_REQUEST_FILES : changes
    PULL_REQUESTS ||--o{ REVIEW_SESSIONS : triggers
    REVIEW_SESSIONS ||--o{ REVIEW_FINDINGS : discovers
    REVIEW_SESSIONS ||--o{ AGENT_EXECUTIONS : records
    REVIEW_SESSIONS ||--o{ EVALUATION_METRICS : measures
    REVIEW_SESSIONS ||--o{ GITHUB_COMMENTS : publishes
    REVIEW_FINDINGS ||--o{ REPAIR_ATTEMPTS : initiates
    REVIEW_FINDINGS |o--o{ GITHUB_COMMENTS : references
    REPAIR_ATTEMPTS ||--o{ REPAIR_PATCHES : produces
    REPAIR_ATTEMPTS ||--o{ SANDBOX_EXECUTIONS : verifies
    SANDBOX_EXECUTIONS ||--o{ TEST_RESULTS : generates

    ROLES {
        smallint id PK
        varchar name UK
    }

    USERS {
        uuid id PK "DEFAULT gen_random_uuid()"
        varchar email UK "nullable"
        varchar password_hash "nullable"
        varchar display_name
        bigint github_user_id UK "nullable"
        varchar github_login
        timestamptz created_at "DEFAULT now()"
        timestamptz updated_at "DEFAULT now()"
    }

    USER_ROLES {
        uuid user_id PK, FK
        smallint role_id PK, FK
    }

    GITHUB_INSTALLATIONS {
        uuid id PK "DEFAULT gen_random_uuid()"
        bigint installation_id UK
        uuid owner_user_id FK "nullable, REFERENCES users(id) ON DELETE SET NULL"
        varchar account_login
        varchar account_type
        boolean active
        timestamptz suspended_at
        timestamptz created_at "DEFAULT now()"
        timestamptz updated_at "DEFAULT now()"
    }

    REPOSITORIES {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid installation_id FK "REFERENCES github_installations(id) ON DELETE CASCADE"
        bigint github_repo_id UK
        varchar full_name
        varchar default_branch
        boolean private
        boolean active
        boolean auto_review
        jsonb settings
        timestamptz created_at "DEFAULT now()"
        timestamptz updated_at "DEFAULT now()"
    }

    PULL_REQUESTS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid repository_id FK "REFERENCES repositories(id) ON DELETE CASCADE"
        integer number
        text title
        text description
        varchar author_login
        varchar head_sha
        varchar head_ref
        varchar base_sha
        varchar base_ref
        boolean draft
        varchar state
        timestamptz github_updated_at
        timestamptz created_at "DEFAULT now()"
        timestamptz updated_at "DEFAULT now()"
    }

    PULL_REQUEST_FILES {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid pull_request_id FK "REFERENCES pull_requests(id) ON DELETE CASCADE"
        varchar commit_sha
        text file_path
        text previous_path
        varchar status
        integer additions
        integer deletions
        text patch "nullable"
        timestamptz created_at "DEFAULT now()"
    }

    WEBHOOK_DELIVERIES {
        uuid id PK "DEFAULT gen_random_uuid()"
        varchar delivery_id UK
        varchar event_type
        varchar action
        varchar outcome "ACCEPTED, IGNORED"
        timestamptz received_at "DEFAULT now()"
    }

    REVIEW_SESSIONS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid pull_request_id FK "REFERENCES pull_requests(id) ON DELETE CASCADE"
        varchar commit_sha
        varchar delivery_id "PARTIAL UNIQUE (delivery_id IS NOT NULL)"
        varchar status "QUEUED, RUNNING, COMPLETED, FAILED, SUPERSEDED"
        integer attempts
        timestamptz next_attempt_at
        varchar locked_by
        timestamptz lease_expires_at
        text last_error
        timestamptz started_at
        timestamptz finished_at
        timestamptz created_at "DEFAULT now()"
        timestamptz updated_at "DEFAULT now()"
    }

    REVIEW_FINDINGS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid review_session_id FK "REFERENCES review_sessions(id) ON DELETE CASCADE"
        text file_path
        integer line_start
        integer line_end
        text title
        text description
        varchar category
        varchar severity
        numeric confidence "CHECK (0 <= confidence <= 1)"
        text evidence
        text suggested_fix
        boolean auto_repairable
        varchar source
        timestamptz created_at "DEFAULT now()"
    }

    REPAIR_ATTEMPTS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid finding_id FK "REFERENCES review_findings(id) ON DELETE CASCADE"
        integer attempt_no
        varchar status
        timestamptz created_at "DEFAULT now()"
        timestamptz updated_at "DEFAULT now()"
    }

    REPAIR_PATCHES {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid repair_attempt_id FK "REFERENCES repair_attempts(id) ON DELETE CASCADE"
        text unified_diff
        timestamptz created_at "DEFAULT now()"
    }

    SANDBOX_EXECUTIONS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid repair_attempt_id FK "REFERENCES repair_attempts(id) ON DELETE CASCADE"
        varchar image
        integer exit_code
        boolean timed_out
        bigint duration_ms
        text log_ref
        timestamptz created_at "DEFAULT now()"
    }

    TEST_RESULTS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid sandbox_execution_id FK "REFERENCES sandbox_executions(id) ON DELETE CASCADE"
        text suite
        integer passed
        integer failed
        integer skipped
        timestamptz created_at "DEFAULT now()"
    }

    AGENT_EXECUTIONS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid review_session_id FK "REFERENCES review_sessions(id) ON DELETE CASCADE"
        varchar node_name
        varchar status
        integer input_tokens
        integer output_tokens
        bigint duration_ms
        text error
        timestamptz created_at "DEFAULT now()"
    }

    EVALUATION_METRICS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid review_session_id FK "REFERENCES review_sessions(id) ON DELETE CASCADE"
        varchar metric_name
        double_precision metric_value
        varchar model_config
        timestamptz created_at "DEFAULT now()"
    }

    GITHUB_COMMENTS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid review_session_id FK "REFERENCES review_sessions(id) ON DELETE CASCADE"
        uuid finding_id FK "REFERENCES review_findings(id) ON DELETE SET NULL"
        bigint github_comment_id
        varchar commit_sha
        varchar fingerprint
        timestamptz created_at "DEFAULT now()"
    }

    AUDIT_LOGS {
        uuid id PK "DEFAULT gen_random_uuid()"
        uuid actor_id FK "REFERENCES users(id) ON DELETE SET NULL"
        varchar action
        varchar target
        jsonb details
        timestamptz created_at "DEFAULT now()"
    }
```

---

## 2. Relational Explanations

1. **`roles` and `users` (via `user_roles`)**: Implements Role-Based Access Control (RBAC). The `roles` table is seeded with immutable system roles (`ADMIN`, `DEVELOPER`, `VIEWER`), and `user_roles` acts as a composite primary key join table (`user_id`, `role_id`). Deleting a user cascades and removes their role assignments.
2. **`users` to `github_installations`**: Represents GitHub App installations. The owner is `NULL` until a signed-in user claims the installation, because installation webhooks do not identify a platform user. A user can connect multiple GitHub organizations or personal accounts, and deleting a user account leaves the installation and its history in place without an owner.
3. **`github_installations` to `repositories`**: Captures repositories synchronized from a GitHub installation. Every repository is tied to an active installation, and repositories carry repository-specific analysis configurations stored in a flexible `JSONB` `settings` column.
4. **`repositories` to `pull_requests`**: Stores pull requests submitted to a repository. Each pull request tracks the PR number, author, current head commit SHA, and lifecycle state (`OPEN`, `CLOSED`, `MERGED`).
5. **`pull_requests` to `review_sessions`**: Tracks autonomous review execution runs triggered for a pull request. A review session records the exact `commit_sha` analyzed, start and finish timestamps, and overall execution status.
6. **`review_sessions` to `review_findings`**: Stores distinct defects, code quality violations, and security vulnerabilities detected during a review session. Each finding contains line ranges, categorizations, severity levels, and confidence scores.
7. **`review_findings` to `repair_attempts`**: Models autonomous repair loops. When a finding is marked as `auto_repairable`, the agent can iterate through multiple repair attempts, tracking lifecycle statuses from generation to test execution and validation.
8. **`repair_attempts` to `repair_patches`**: Captures concrete code alterations produced for a repair attempt, persisted as standard unified diff text ready for staging or application.
9. **`repair_attempts` to `sandbox_executions`**: Tracks isolated Docker container runs executing within hardened sandboxes. Each execution records exit codes, timeouts, duration, and log references.
10. **`sandbox_executions` to `test_results`**: Records test execution outcomes (passed, failed, skipped) for each test suite executed inside the sandbox environment.
11. **`review_sessions` to `agent_executions`**: Provides fine-grained observability into LangGraph agent node execution, recording node transitions, input/output token counts, durations, and node-level errors.
12. **`review_sessions` to `evaluation_metrics`**: Records quantitative benchmarking and evaluation data (e.g., recall, precision, latency) for a session against specified model configurations.
13. **`review_sessions` and `review_findings` to `github_comments`**: Tracks comments submitted back to GitHub PRs. Each comment maintains a foreign key to the review session and optionally to the specific finding, as well as a deduplication fingerprint.
14. **`users` to `audit_logs`**: Provides an append-only audit trail recording actions taken by users or system actors. Deleting a user sets `actor_id` to `NULL` to ensure audit records remain intact for compliance.
15. **`pull_requests` to `pull_request_files`**: Stores the files changed by a pull request as of a specific commit, so files from an older commit are never mistaken for the latest ones. `patch` is `NULL` when GitHub omits the diff.
16. **`webhook_deliveries`**: Records every supported webhook event, including those that never create a review session. Payloads are not stored.

---

## 3. Idempotency Constraints & Integrity Guarantees

The database schema guarantees consistency, idempotency, and data hygiene through explicit relational constraints:

- **One Session Per PR Commit (`review_sessions`)**:
  ```sql
  UNIQUE (pull_request_id, commit_sha)
  ```
  Prevents duplicate review processing if multiple events arrive for the same commit SHA on a pull request.
- **Webhook Delivery Deduplication (`review_sessions`)**:
  ```sql
  CREATE UNIQUE INDEX uq_review_sessions_delivery ON review_sessions(delivery_id) WHERE delivery_id IS NOT NULL;
  ```
  Ensures GitHub webhook retries bearing the same `X-GitHub-Delivery` GUID are never processed twice, while allowing sessions created manually or through CLI tools to have `delivery_id = NULL`.
- **Webhook Deduplication for All Events (`webhook_deliveries`)**: `delivery_id` is unique across every supported event type, not only those that start a review.
- **Recoverable Jobs (`review_sessions`)**: A `RUNNING` session must have `locked_by` and `lease_expires_at`, so a crashed worker's job can be detected and requeued. A job awaiting retry is `QUEUED` with a future `next_attempt_at`.
- **Sign-in Method (`users`)**: Every user must have either a `github_user_id` or both an email and a password hash.
- **Comment Deduplication (`github_comments`)**:
  ```sql
  UNIQUE (review_session_id, fingerprint)
  ```
  Ensures identical findings within a review session do not create duplicate or noisy comments on GitHub PR threads.
- **Unique Pull Request Numbers per Repo (`pull_requests`)**:
  ```sql
  UNIQUE (repository_id, number)
  ```
  Maintains exact alignment with GitHub repository PR numbering.
- **Sequential Repair Attempts (`repair_attempts`)**:
  ```sql
  UNIQUE (finding_id, attempt_no)
  ```
  Guarantees attempt sequencing per finding without numbering collisions.
- **Bounded Confidence Scores (`review_findings`)**:
  ```sql
  CHECK (confidence BETWEEN 0 AND 1)
  ```
  Strictly validates that LLM confidence scores remain normalized mathematical probabilities.
- **Auditing Integrity via `ON DELETE SET NULL`**:
  - `github_comments.finding_id`: If a finding is deleted, comments remain on GitHub with `finding_id = NULL`.
  - `audit_logs.actor_id`: If a user account is deleted, the historical audit trail is retained with `actor_id = NULL`.
- **Automatic `updated_at` Maintenance (`V2__updated_at_trigger.sql`)**:
  A PostgreSQL trigger function `set_updated_at()` automatically synchronizes `updated_at = now()` on updates across all mutable tables (`users`, `github_installations`, `repositories`, `pull_requests`, `review_sessions`, `repair_attempts`), ensuring accurate audit timestamps regardless of whether writes occur via JPA, raw SQL, or migrations.
