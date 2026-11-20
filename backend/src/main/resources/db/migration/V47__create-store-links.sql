-- The store's own page: its suggested order, its orders and deliveries, and reporting a problem. One link per place,
-- not per delivery, so it keeps working from one order to the next.

-- Finds the organization from the hash of the token in the URL before any organization is known; only hashes here
CREATE TABLE store_link_keys (
    token_hash      BYTEA PRIMARY KEY,
    organization_id UUID  NOT NULL REFERENCES organizations (id) ON DELETE CASCADE
);

CREATE TABLE store_links (
    location_id     UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    token_hash      BYTEA       NOT NULL UNIQUE,
    -- Encrypted, so every notice to the store carries the same link
    token           TEXT        NOT NULL,
    -- Moved forward each time the store hears from the organization
    expires_at      TIMESTAMPTZ NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL
);

ALTER TABLE store_links ENABLE ROW LEVEL SECURITY;
ALTER TABLE store_links FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON store_links
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

-- The suggested order is a notice like the others; its stop_id and route_id are the offer's id
ALTER TABLE notifications DROP CONSTRAINT notifications_kind_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_kind_check CHECK (kind IN ('ROUTE_STARTED', 'NEXT_STOP',
    'DELIVERED', 'FAILED', 'OFFICE_REPLY', 'ETA_CHANGED', 'DISPATCH_ALERT', 'SUGGESTED_ORDER'));
ALTER TABLE notification_templates DROP CONSTRAINT notification_templates_kind_check;
ALTER TABLE notification_templates ADD CONSTRAINT notification_templates_kind_check CHECK (kind IN ('ROUTE_STARTED',
    'NEXT_STOP', 'DELIVERED', 'FAILED', 'OFFICE_REPLY', 'ETA_CHANGED', 'DISPATCH_ALERT', 'SUGGESTED_ORDER'));
