-- The office and the driver talk about an incident in its own thread. The phone gives each message its id, so a
-- message sent again after losing signal is stored once
CREATE TABLE incident_messages (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    incident_id     UUID        NOT NULL REFERENCES incidents (id) ON DELETE CASCADE,
    author          TEXT        NOT NULL,
    author_id       UUID        NOT NULL,
    body            TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT incident_messages_author_check CHECK (author IN ('OFFICE', 'DRIVER')),
    CONSTRAINT incident_messages_body_check CHECK (length(body) BETWEEN 1 AND 1000)
);

CREATE INDEX incident_messages_incident_idx ON incident_messages (organization_id, incident_id, created_at);

ALTER TABLE incident_messages ENABLE ROW LEVEL SECURITY;
ALTER TABLE incident_messages FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON incident_messages
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

-- The office answers what a customer asked from the tracking page, once per request
ALTER TABLE customer_requests ADD COLUMN reply TEXT;
ALTER TABLE customer_requests ADD COLUMN replied_at TIMESTAMPTZ;
ALTER TABLE customer_requests ADD COLUMN replied_by UUID;
ALTER TABLE customer_requests ADD CONSTRAINT customer_requests_reply_check
    CHECK (length(reply) BETWEEN 1 AND 500 AND replied_at IS NOT NULL OR reply IS NULL);

-- The answer reaches the customer like the other notices. A stop gets each notice once per channel, except answers:
-- one per request, so the reference tells them apart (the zero id for every other notice)
ALTER TABLE notifications ADD COLUMN reference_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000';
ALTER TABLE notifications DROP CONSTRAINT notifications_once_key;
ALTER TABLE notifications ADD CONSTRAINT notifications_once_key
    UNIQUE (organization_id, stop_id, kind, channel, reference_id);
ALTER TABLE notifications DROP CONSTRAINT notifications_kind_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_kind_check CHECK (kind IN ('ROUTE_STARTED', 'NEXT_STOP',
    'DELIVERED', 'FAILED', 'OFFICE_REPLY'));
ALTER TABLE notification_templates DROP CONSTRAINT notification_templates_kind_check;
ALTER TABLE notification_templates ADD CONSTRAINT notification_templates_kind_check CHECK (kind IN ('ROUTE_STARTED',
    'NEXT_STOP', 'DELIVERED', 'FAILED', 'OFFICE_REPLY'));
