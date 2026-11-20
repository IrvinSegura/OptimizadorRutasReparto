-- Notices to customers (WhatsApp and email), the public tracking page with its ratings, and the alerts dispatchers
-- see. Stops and routes belong to dispatch, so they are not foreign keys here.

-- WhatsApp Business (Cloud API) number of each organization. The key table resolves the public key in the webhook URL
-- to its organization before any organization is known: no row-level security on purpose, and nothing secret in it
CREATE TABLE whatsapp_channel_keys (
    channel_key     TEXT PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT whatsapp_channel_keys_organization_key UNIQUE (organization_id)
);

CREATE TABLE whatsapp_channels (
    organization_id      UUID        PRIMARY KEY REFERENCES organizations (id) ON DELETE CASCADE,
    phone_number_id      TEXT        NOT NULL,
    display_phone_number TEXT,
    -- Encrypted at rest: the token sends messages as the business, the app secret verifies Meta's signatures
    access_token         TEXT        NOT NULL,
    app_secret           TEXT        NOT NULL,
    -- Generated here and pasted into Meta's webhook settings
    verify_token         TEXT        NOT NULL,
    enabled              BOOLEAN     NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL,
    updated_at           TIMESTAMPTZ NOT NULL
);

-- What each kind of notice says. A missing row means the defaults; WhatsApp only lets a business write first with a
-- template approved in WhatsApp Manager, so WhatsApp sends that template and email sends the text below
CREATE TABLE notification_templates (
    organization_id   UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    kind              TEXT        NOT NULL,
    enabled           BOOLEAN     NOT NULL,
    whatsapp_template TEXT        NOT NULL,
    whatsapp_language TEXT        NOT NULL,
    email_subject     TEXT        NOT NULL,
    email_body        TEXT        NOT NULL,
    updated_at        TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (organization_id, kind),
    CONSTRAINT notification_templates_kind_check CHECK (kind IN ('ROUTE_STARTED', 'NEXT_STOP', 'DELIVERED',
        'FAILED')),
    CONSTRAINT notification_templates_name_check CHECK (whatsapp_template ~ '^[a-z0-9_]{1,512}$'),
    CONSTRAINT notification_templates_language_check CHECK (whatsapp_language ~ '^[a-z]{2,3}(_[A-Z]{2})?$'),
    CONSTRAINT notification_templates_subject_check CHECK (length(email_subject) BETWEEN 1 AND 200),
    CONSTRAINT notification_templates_body_check CHECK (length(email_body) BETWEEN 1 AND 2000)
);

CREATE TABLE notification_settings (
    organization_id UUID        PRIMARY KEY REFERENCES organizations (id) ON DELETE CASCADE,
    email_enabled   BOOLEAN     NOT NULL,
    -- Where customers' replies to an email go; the platform's own address sends it
    reply_to        TEXT,
    updated_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT notification_settings_reply_to_check CHECK (length(reply_to) <= 254)
);

-- One notice per stop, kind and channel: the unique key makes a redelivered event or a second listener harmless
CREATE TABLE notifications (
    id                  UUID        PRIMARY KEY,
    organization_id     UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    stop_id             UUID        NOT NULL,
    route_id            UUID        NOT NULL,
    service_date        DATE        NOT NULL,
    kind                TEXT        NOT NULL,
    channel             TEXT        NOT NULL,
    recipient           TEXT        NOT NULL,
    subject             TEXT,
    body                TEXT        NOT NULL,
    template_name       TEXT,
    template_language   TEXT,
    template_parameters JSONB       NOT NULL DEFAULT '[]',
    status              TEXT        NOT NULL,
    attempts            INT         NOT NULL DEFAULT 0,
    next_attempt_at     TIMESTAMPTZ,
    last_error          TEXT,
    provider_message_id TEXT,
    created_at          TIMESTAMPTZ NOT NULL,
    sent_at             TIMESTAMPTZ,
    updated_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT notifications_once_key UNIQUE (organization_id, stop_id, kind, channel),
    CONSTRAINT notifications_kind_check CHECK (kind IN ('ROUTE_STARTED', 'NEXT_STOP', 'DELIVERED', 'FAILED')),
    CONSTRAINT notifications_channel_check CHECK (channel IN ('WHATSAPP', 'EMAIL')),
    CONSTRAINT notifications_status_check CHECK (status IN ('QUEUED', 'SENT', 'DELIVERED', 'READ', 'FAILED')),
    CONSTRAINT notifications_queue_check CHECK (status <> 'QUEUED' OR next_attempt_at IS NOT NULL),
    CONSTRAINT notifications_error_check CHECK (length(last_error) <= 500)
);

CREATE INDEX notifications_due_idx ON notifications (organization_id, next_attempt_at) WHERE status = 'QUEUED';
CREATE INDEX notifications_stop_idx ON notifications (organization_id, stop_id);
CREATE INDEX notifications_day_idx ON notifications (organization_id, service_date);
CREATE INDEX notifications_provider_idx ON notifications (organization_id, provider_message_id)
    WHERE provider_message_id IS NOT NULL;

-- The link each customer receives to follow their stop. The key table finds the organization from the hash of the
-- token in the URL before any organization is known; only hashes are in it
CREATE TABLE tracking_link_keys (
    token_hash      BYTEA PRIMARY KEY,
    organization_id UUID  NOT NULL REFERENCES organizations (id) ON DELETE CASCADE
);

CREATE TABLE tracking_links (
    stop_id         UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    route_id        UUID        NOT NULL,
    token_hash      BYTEA       NOT NULL UNIQUE,
    -- Encrypted, so every later notice of the stop carries the same link
    token           TEXT        NOT NULL,
    expires_at      TIMESTAMPTZ NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL
);

-- What the customer thought of the delivery, once per stop
CREATE TABLE delivery_ratings (
    stop_id         UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    route_id        UUID        NOT NULL,
    service_date    DATE        NOT NULL,
    score           SMALLINT    NOT NULL,
    comment         TEXT,
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT delivery_ratings_score_check CHECK (score BETWEEN 1 AND 5),
    CONSTRAINT delivery_ratings_comment_check CHECK (length(comment) <= 500)
);

CREATE INDEX delivery_ratings_day_idx ON delivery_ratings (organization_id, service_date);

-- Things on the street a dispatcher should look at. The dedupe key holds what makes an alert the same one (the stop
-- for a delay, the leg for a detour), so announcing it twice stores it once
CREATE TABLE dispatch_alerts (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    service_date    DATE        NOT NULL,
    route_id        UUID        NOT NULL,
    stop_id         UUID,
    kind            TEXT        NOT NULL,
    dedupe_key      TEXT        NOT NULL,
    vehicle_name    TEXT        NOT NULL,
    customer_name   TEXT,
    minutes_late    INT,
    distance_m      INT,
    reason          TEXT,
    created_at      TIMESTAMPTZ NOT NULL,
    acknowledged_at TIMESTAMPTZ,
    acknowledged_by UUID,
    CONSTRAINT dispatch_alerts_once_key UNIQUE (organization_id, dedupe_key),
    CONSTRAINT dispatch_alerts_kind_check CHECK (kind IN ('RUNNING_LATE', 'OFF_ROUTE', 'OUTSIDE_GEOFENCE',
        'STOP_FAILED'))
);

CREATE INDEX dispatch_alerts_day_idx ON dispatch_alerts (organization_id, service_date, created_at);

ALTER TABLE whatsapp_channels ENABLE ROW LEVEL SECURITY;
ALTER TABLE whatsapp_channels FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON whatsapp_channels
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE notification_templates ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification_templates FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON notification_templates
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE notification_settings ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification_settings FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON notification_settings
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE notifications ENABLE ROW LEVEL SECURITY;
ALTER TABLE notifications FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON notifications
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE tracking_links ENABLE ROW LEVEL SECURITY;
ALTER TABLE tracking_links FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON tracking_links
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE delivery_ratings ENABLE ROW LEVEL SECURITY;
ALTER TABLE delivery_ratings FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON delivery_ratings
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE dispatch_alerts ENABLE ROW LEVEL SECURITY;
ALTER TABLE dispatch_alerts FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON dispatch_alerts
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
