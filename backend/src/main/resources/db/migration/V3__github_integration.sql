-- Phase 2: GitHub login, webhook intake, PR metadata and durable review jobs.
-- review_sessions doubles as the job table: PostgreSQL is the source of truth and Redis only wakes workers.

-- Users may sign in with GitHub, in which case there is no password and possibly no visible email.
ALTER TABLE users
    ALTER COLUMN password_hash DROP NOT NULL,
    ALTER COLUMN email DROP NOT NULL,
    ADD COLUMN github_user_id BIGINT UNIQUE,
    ADD COLUMN github_login   VARCHAR(255),
    ADD CONSTRAINT ck_users_login_method
        CHECK (github_user_id IS NOT NULL OR (email IS NOT NULL AND password_hash IS NOT NULL));

-- Installation webhooks do not identify one of our users, so the owner is linked later.
ALTER TABLE github_installations
    ALTER COLUMN owner_user_id DROP NOT NULL,
    ADD COLUMN account_type VARCHAR(32),
    ADD COLUMN suspended_at TIMESTAMPTZ;
CREATE INDEX idx_installations_owner ON github_installations(owner_user_id);

-- Inactive means access was removed on GitHub; the review history is kept.
ALTER TABLE repositories
    ADD COLUMN private BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN active  BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE pull_requests
    ADD COLUMN description       TEXT,
    ADD COLUMN head_ref          VARCHAR(255),
    ADD COLUMN base_ref          VARCHAR(255),
    ADD COLUMN base_sha          VARCHAR(64),
    ADD COLUMN draft             BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN github_updated_at TIMESTAMPTZ; -- lets out-of-order webhooks be ignored

CREATE TABLE pull_request_files (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    pull_request_id UUID NOT NULL REFERENCES pull_requests(id) ON DELETE CASCADE,
    commit_sha      VARCHAR(64) NOT NULL,
    file_path       TEXT NOT NULL,
    previous_path   TEXT,
    status          VARCHAR(16) NOT NULL
        CHECK (status IN ('ADDED', 'MODIFIED', 'REMOVED', 'RENAMED', 'COPIED', 'CHANGED', 'UNCHANGED')),
    additions       INTEGER NOT NULL DEFAULT 0 CHECK (additions >= 0),
    deletions       INTEGER NOT NULL DEFAULT 0 CHECK (deletions >= 0),
    patch           TEXT, -- GitHub omits it for binary and very large files
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (pull_request_id, commit_sha, file_path)
);

-- One row per X-GitHub-Delivery, for every event type. Payloads are deliberately not stored.
CREATE TABLE webhook_deliveries (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    delivery_id VARCHAR(64) NOT NULL UNIQUE,
    event_type  VARCHAR(64) NOT NULL,
    action      VARCHAR(64),
    outcome     VARCHAR(16) NOT NULL CHECK (outcome IN ('ACCEPTED', 'IGNORED')),
    received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- A job waiting to be retried is QUEUED with a future next_attempt_at.
ALTER TABLE review_sessions
    ADD COLUMN attempts         INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    ADD COLUMN next_attempt_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN locked_by        VARCHAR(128),
    ADD COLUMN lease_expires_at TIMESTAMPTZ,
    ADD COLUMN last_error       TEXT,
    ADD CONSTRAINT ck_review_sessions_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'SUPERSEDED')),
    -- Without a lease, a crashed worker's job could never be recovered.
    ADD CONSTRAINT ck_review_sessions_running_lease
        CHECK (status <> 'RUNNING' OR (locked_by IS NOT NULL AND lease_expires_at IS NOT NULL));
CREATE INDEX idx_review_sessions_due ON review_sessions(next_attempt_at) WHERE status = 'QUEUED';
CREATE INDEX idx_review_sessions_lease ON review_sessions(lease_expires_at) WHERE status = 'RUNNING';
