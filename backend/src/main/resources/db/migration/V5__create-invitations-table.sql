-- Invitations to join an organization. The link holds a secret token; only its SHA-256 hash is stored, like refresh
-- tokens. No row-level security, like organizations: an invitation is looked up by its token before anyone knows which
-- organization it belongs to, and every other query filters by the organization explicitly.
CREATE TABLE invitations (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    email           TEXT        NOT NULL,
    role            TEXT        NOT NULL,
    token_hash      BYTEA       NOT NULL,
    invited_by      UUID        REFERENCES users (id) ON DELETE SET NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    expires_at      TIMESTAMPTZ NOT NULL,
    accepted_at     TIMESTAMPTZ,
    revoked_at      TIMESTAMPTZ,
    CONSTRAINT invitations_token_hash_key UNIQUE (token_hash),
    CONSTRAINT invitations_email_lowercase_check CHECK (email = lower(email)),
    -- Nobody joins as owner: an organization keeps the one who created it
    CONSTRAINT invitations_role_check CHECK (role IN ('ADMIN', 'DISPATCHER', 'VIEWER'))
);

CREATE INDEX invitations_organization_idx ON invitations (organization_id, created_at DESC);
