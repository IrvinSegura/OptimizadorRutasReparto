-- Links to choose a new password, sent by email to whoever forgot theirs. Stored as SHA-256 hashes, never in clear;
-- each works once and for a short while. Looked up by hash before anyone is signed in and tied to an account rather
-- than an organization, so there is no row-level security, like users itself.
CREATE TABLE password_reset_tokens (
    id         UUID        PRIMARY KEY,
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash BYTEA       NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT password_reset_tokens_token_hash_key UNIQUE (token_hash)
);

CREATE INDEX password_reset_tokens_user_idx ON password_reset_tokens (user_id, created_at);
CREATE INDEX password_reset_tokens_expires_at_idx ON password_reset_tokens (expires_at);
