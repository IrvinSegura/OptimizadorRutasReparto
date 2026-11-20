-- Other systems of the business talk to the platform: they call the API with a key of their organization, and they
-- hear about deliveries through webhooks.

-- API keys. Only the SHA-256 hash of a key is kept (it is 256 random bits, nothing to slow down), plus a short
-- prefix so people can tell their keys apart. A revoked key stays listed and stops working.
CREATE TABLE api_keys (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name            TEXT        NOT NULL,
    prefix          TEXT        NOT NULL,
    key_hash        BYTEA       NOT NULL UNIQUE,
    scopes          TEXT[]      NOT NULL,
    created_by      UUID        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    last_used_at    TIMESTAMPTZ,
    revoked_at      TIMESTAMPTZ,
    CONSTRAINT api_keys_name_check CHECK (length(name) BETWEEN 1 AND 60),
    CONSTRAINT api_keys_scopes_check CHECK (
        cardinality(scopes) > 0 AND scopes <@ ARRAY['orders:read', 'orders:write', 'routes:read']::TEXT[])
);

CREATE INDEX api_keys_organization_idx ON api_keys (organization_id, created_at DESC);

ALTER TABLE api_keys ENABLE ROW LEVEL SECURITY;
ALTER TABLE api_keys FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON api_keys
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

-- A request brings a key but no organization: this table finds the organization from the key's hash before any is
-- bound, like tracking_link_keys. Only hashes are in it
CREATE TABLE api_key_lookup (
    key_hash        BYTEA PRIMARY KEY,
    organization_id UUID  NOT NULL REFERENCES organizations (id) ON DELETE CASCADE
);

-- Where each organization wants to hear about its deliveries. The signing secret is encrypted (the platform signs
-- with it), never hashed
CREATE TABLE webhook_endpoints (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    url             TEXT        NOT NULL,
    description     TEXT,
    events          TEXT[]      NOT NULL,
    secret          TEXT        NOT NULL,
    active          BOOLEAN     NOT NULL DEFAULT TRUE,
    created_by      UUID        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT webhook_endpoints_org_id_key UNIQUE (organization_id, id),
    CONSTRAINT webhook_endpoints_url_check CHECK (length(url) <= 500),
    CONSTRAINT webhook_endpoints_description_check CHECK (length(description) <= 120),
    CONSTRAINT webhook_endpoints_events_check CHECK (cardinality(events) > 0)
);

CREATE INDEX webhook_endpoints_organization_idx ON webhook_endpoints (organization_id, created_at);

ALTER TABLE webhook_endpoints ENABLE ROW LEVEL SECURITY;
ALTER TABLE webhook_endpoints FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON webhook_endpoints
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

-- One event for one endpoint, sent until it is answered with 2xx or the retries run out. The event id is the same
-- every time the same thing happens (a replayed event queues nothing twice) and travels in the X-Webhook-Id header
CREATE TABLE webhook_deliveries (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL,
    endpoint_id     UUID        NOT NULL,
    event_id        UUID        NOT NULL,
    event_type      TEXT        NOT NULL,
    payload         TEXT        NOT NULL,
    status          TEXT        NOT NULL,
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ,
    response_status INT,
    last_error      TEXT,
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    delivered_at    TIMESTAMPTZ,
    CONSTRAINT webhook_deliveries_endpoint_fkey FOREIGN KEY (organization_id, endpoint_id)
        REFERENCES webhook_endpoints (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT webhook_deliveries_event_key UNIQUE (endpoint_id, event_id),
    CONSTRAINT webhook_deliveries_status_check CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT webhook_deliveries_error_check CHECK (length(last_error) <= 300),
    CONSTRAINT webhook_deliveries_pending_check CHECK ((status = 'PENDING') = (next_attempt_at IS NOT NULL))
);

CREATE INDEX webhook_deliveries_due_idx ON webhook_deliveries (organization_id, next_attempt_at)
    WHERE status = 'PENDING';
CREATE INDEX webhook_deliveries_endpoint_idx ON webhook_deliveries (organization_id, endpoint_id, created_at DESC);
CREATE INDEX webhook_deliveries_finished_idx ON webhook_deliveries (organization_id, updated_at)
    WHERE status <> 'PENDING';

ALTER TABLE webhook_deliveries ENABLE ROW LEVEL SECURITY;
ALTER TABLE webhook_deliveries FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON webhook_deliveries
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
