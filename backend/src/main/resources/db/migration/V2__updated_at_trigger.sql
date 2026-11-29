-- Phase 1 Migration: Add auto-update trigger for updated_at timestamps.
-- This guarantees updated_at is refreshed on UPDATE operations regardless of
-- whether writes originate from JPA, raw SQL, or background jobs.

CREATE OR REPLACE FUNCTION set_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_users_updated_at
BEFORE UPDATE ON users
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_github_installations_updated_at
BEFORE UPDATE ON github_installations
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_repositories_updated_at
BEFORE UPDATE ON repositories
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_pull_requests_updated_at
BEFORE UPDATE ON pull_requests
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_review_sessions_updated_at
BEFORE UPDATE ON review_sessions
FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TRIGGER trg_repair_attempts_updated_at
BEFORE UPDATE ON repair_attempts
FOR EACH ROW EXECUTE FUNCTION set_updated_at();
