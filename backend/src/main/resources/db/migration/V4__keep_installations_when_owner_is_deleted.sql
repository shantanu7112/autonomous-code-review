-- An installation can serve several people, so deleting its owner's account must not delete its review history.
ALTER TABLE github_installations
    DROP CONSTRAINT github_installations_owner_user_id_fkey,
    ADD CONSTRAINT github_installations_owner_user_id_fkey
        FOREIGN KEY (owner_user_id) REFERENCES users(id) ON DELETE SET NULL;
