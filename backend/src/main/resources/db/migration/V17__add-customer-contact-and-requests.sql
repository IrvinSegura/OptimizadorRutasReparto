-- How customers reach the organization, what they ask through their tracking page, and who asked not to get emails.

-- The phone customers and drivers call: one per organization, shown on the tracking page and in the driver app
ALTER TABLE organizations ADD COLUMN contact_phone TEXT;
ALTER TABLE organizations ADD CONSTRAINT organizations_contact_phone_check
    CHECK (contact_phone ~ '^\+?[0-9][0-9 ()-]{6,24}$');

-- What a customer asks from the tracking page: they will not be there, another day, how to deliver, or a problem with
-- what they received. Stops belong to dispatch, so they are not foreign keys here
CREATE TABLE customer_requests (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    stop_id         UUID        NOT NULL,
    route_id        UUID        NOT NULL,
    service_date    DATE        NOT NULL,
    customer_name   TEXT        NOT NULL,
    kind            TEXT        NOT NULL,
    message         TEXT,
    preferred_date  DATE,
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT customer_requests_kind_check CHECK (kind IN ('NOT_AVAILABLE', 'RESCHEDULE', 'INSTRUCTIONS',
        'PROBLEM')),
    CONSTRAINT customer_requests_message_check CHECK (length(message) <= 500),
    CONSTRAINT customer_requests_date_check CHECK (kind <> 'RESCHEDULE' OR preferred_date IS NOT NULL)
);

CREATE INDEX customer_requests_stop_idx ON customer_requests (organization_id, stop_id, created_at);
CREATE INDEX customer_requests_day_idx ON customer_requests (organization_id, service_date);

-- A customer who unsubscribed from the email notices, by delivery place
CREATE TABLE notification_opt_outs (
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    location_id     UUID        NOT NULL,
    channel         TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (organization_id, location_id, channel),
    CONSTRAINT notification_opt_outs_channel_check CHECK (channel IN ('EMAIL', 'WHATSAPP'))
);

-- A customer's request is also an alert for the dispatchers, with what they wrote
ALTER TABLE dispatch_alerts ADD COLUMN detail TEXT;
ALTER TABLE dispatch_alerts ADD CONSTRAINT dispatch_alerts_detail_check CHECK (length(detail) <= 600);
ALTER TABLE dispatch_alerts DROP CONSTRAINT dispatch_alerts_kind_check;
ALTER TABLE dispatch_alerts ADD CONSTRAINT dispatch_alerts_kind_check CHECK (kind IN ('RUNNING_LATE', 'OFF_ROUTE',
    'OUTSIDE_GEOFENCE', 'STOP_FAILED', 'CUSTOMER_REQUEST'));

ALTER TABLE customer_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE customer_requests FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON customer_requests
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE notification_opt_outs ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification_opt_outs FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON notification_opt_outs
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
