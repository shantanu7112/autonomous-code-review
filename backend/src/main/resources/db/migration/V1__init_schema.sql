-- Core schema (Phase 1). gen_random_uuid() is built in on PostgreSQL 13+.

CREATE TABLE roles (
    id   SMALLINT PRIMARY KEY,
    name VARCHAR(32) NOT NULL UNIQUE
);
INSERT INTO roles (id, name) VALUES (1, 'ADMIN'), (2, 'DEVELOPER'), (3, 'VIEWER');

CREATE TABLE users (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    display_name  VARCHAR(120),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE user_roles (
    user_id UUID     NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role_id SMALLINT NOT NULL REFERENCES roles(id),
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE github_installations (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    installation_id BIGINT NOT NULL UNIQUE,
    owner_user_id   UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    account_login   VARCHAR(255) NOT NULL,
    active          BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE repositories (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    installation_id UUID NOT NULL REFERENCES github_installations(id) ON DELETE CASCADE,
    github_repo_id  BIGINT NOT NULL UNIQUE,
    full_name       VARCHAR(255) NOT NULL,
    default_branch  VARCHAR(255),
    auto_review     BOOLEAN NOT NULL DEFAULT TRUE,
    settings        JSONB NOT NULL DEFAULT '{}',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_repositories_installation ON repositories(installation_id);

CREATE TABLE pull_requests (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    repository_id UUID NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    number        INTEGER NOT NULL,
    title         TEXT,
    author_login  VARCHAR(255),
    head_sha      VARCHAR(64) NOT NULL,
    state         VARCHAR(16) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (repository_id, number)
);

CREATE TABLE review_sessions (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    pull_request_id  UUID NOT NULL REFERENCES pull_requests(id) ON DELETE CASCADE,
    commit_sha       VARCHAR(64) NOT NULL,
    delivery_id      VARCHAR(64),
    status           VARCHAR(24) NOT NULL DEFAULT 'QUEUED',
    started_at       TIMESTAMPTZ,
    finished_at      TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- idempotency: one session per PR commit
    UNIQUE (pull_request_id, commit_sha)
);
CREATE UNIQUE INDEX uq_review_sessions_delivery ON review_sessions(delivery_id) WHERE delivery_id IS NOT NULL;

CREATE TABLE review_findings (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    review_session_id UUID NOT NULL REFERENCES review_sessions(id) ON DELETE CASCADE,
    file_path         TEXT NOT NULL,
    line_start        INTEGER NOT NULL,
    line_end          INTEGER NOT NULL,
    title             TEXT NOT NULL,
    description       TEXT NOT NULL,
    category          VARCHAR(24) NOT NULL,
    severity          VARCHAR(16) NOT NULL,
    confidence        NUMERIC(4,3) NOT NULL CHECK (confidence BETWEEN 0 AND 1),
    evidence          TEXT,
    suggested_fix     TEXT,
    auto_repairable   BOOLEAN NOT NULL DEFAULT FALSE,
    source            VARCHAR(48) NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_findings_session ON review_findings(review_session_id);
CREATE INDEX idx_findings_severity ON review_findings(severity);

CREATE TABLE repair_attempts (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    finding_id   UUID NOT NULL REFERENCES review_findings(id) ON DELETE CASCADE,
    attempt_no   INTEGER NOT NULL,
    status       VARCHAR(24) NOT NULL, -- GENERATED, PATCH_APPLIED, TESTS_PASSED, VALIDATED, HUMAN_ACCEPTED, FAILED
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (finding_id, attempt_no)
);

CREATE TABLE repair_patches (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    repair_attempt_id UUID NOT NULL REFERENCES repair_attempts(id) ON DELETE CASCADE,
    unified_diff     TEXT NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE sandbox_executions (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    repair_attempt_id UUID REFERENCES repair_attempts(id) ON DELETE CASCADE,
    image             VARCHAR(255) NOT NULL,
    exit_code         INTEGER,
    timed_out         BOOLEAN NOT NULL DEFAULT FALSE,
    duration_ms       BIGINT,
    log_ref           TEXT, -- Blob Storage URI or local path
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE test_results (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    sandbox_execution_id UUID NOT NULL REFERENCES sandbox_executions(id) ON DELETE CASCADE,
    suite               TEXT,
    passed              INTEGER NOT NULL DEFAULT 0,
    failed              INTEGER NOT NULL DEFAULT 0,
    skipped             INTEGER NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE agent_executions (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    review_session_id UUID NOT NULL REFERENCES review_sessions(id) ON DELETE CASCADE,
    node_name         VARCHAR(64) NOT NULL,
    status            VARCHAR(16) NOT NULL,
    input_tokens      INTEGER NOT NULL DEFAULT 0,
    output_tokens     INTEGER NOT NULL DEFAULT 0,
    duration_ms       BIGINT,
    error             TEXT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_agent_exec_session ON agent_executions(review_session_id);

CREATE TABLE evaluation_metrics (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    review_session_id UUID NOT NULL REFERENCES review_sessions(id) ON DELETE CASCADE,
    metric_name       VARCHAR(64) NOT NULL,
    metric_value      DOUBLE PRECISION NOT NULL,
    model_config      VARCHAR(128),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_eval_session ON evaluation_metrics(review_session_id);

CREATE TABLE github_comments (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    review_session_id UUID NOT NULL REFERENCES review_sessions(id) ON DELETE CASCADE,
    finding_id        UUID REFERENCES review_findings(id) ON DELETE SET NULL,
    github_comment_id BIGINT,
    commit_sha        VARCHAR(64) NOT NULL,
    fingerprint       VARCHAR(128) NOT NULL, -- dedupe key
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (review_session_id, fingerprint)
);

CREATE TABLE audit_logs (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id   UUID REFERENCES users(id) ON DELETE SET NULL,
    action     VARCHAR(64) NOT NULL,
    target     VARCHAR(255),
    details    JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
