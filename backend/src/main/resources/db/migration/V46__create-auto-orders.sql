-- Auto-orders: the day before a store usually orders, it gets its suggested order by WhatsApp or email, with a link
-- to confirm it, change the quantities or skip it this time. Locations, customers and orders belong to other
-- modules, so they are kept by id without foreign keys.

-- Off until an administrator turns it on. Offers go out at send_at the day before the delivery and can be answered
-- until respond_by that same day, both in the organization's time zone
CREATE TABLE auto_order_settings (
    organization_id UUID        PRIMARY KEY REFERENCES organizations (id) ON DELETE CASCADE,
    enabled         BOOLEAN     NOT NULL,
    send_at         TIME        NOT NULL,
    respond_by      TIME        NOT NULL,
    min_confidence  TEXT        NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT auto_order_settings_confidence_check CHECK (min_confidence IN ('HIGH', 'MEDIUM', 'LOW')),
    CONSTRAINT auto_order_settings_times_check CHECK (respond_by > send_at)
);

-- One offer per place and delivery day. An offer past respond_by and still OFFERED is read as expired
CREATE TABLE auto_order_offers (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    location_id     UUID        NOT NULL,
    customer_id     UUID        NOT NULL,
    delivery_date   DATE        NOT NULL,
    -- Per capacity dimension, in base units, as the forecast suggested and as the store confirmed it
    suggested       BIGINT[]    NOT NULL,
    ordered         BIGINT[],
    confidence      TEXT        NOT NULL,
    status          TEXT        NOT NULL,
    order_id        UUID,
    order_ref       TEXT,
    respond_by      TIMESTAMPTZ NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    answered_at     TIMESTAMPTZ,
    CONSTRAINT auto_order_offers_once_key UNIQUE (organization_id, location_id, delivery_date),
    CONSTRAINT auto_order_offers_status_check CHECK (status IN ('OFFERED', 'CONFIRMED', 'DECLINED')),
    CONSTRAINT auto_order_offers_confidence_check CHECK (confidence IN ('HIGH', 'MEDIUM', 'LOW')),
    CONSTRAINT auto_order_offers_order_check CHECK (status <> 'CONFIRMED' OR (order_id IS NOT NULL
        AND order_ref IS NOT NULL AND ordered IS NOT NULL))
);

CREATE INDEX auto_order_offers_day_idx ON auto_order_offers (organization_id, delivery_date);
CREATE INDEX auto_order_offers_location_idx ON auto_order_offers (organization_id, location_id, delivery_date DESC);

-- The automatic round of each delivery day runs once, even with several instances of the API
CREATE TABLE auto_order_rounds (
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    delivery_date   DATE        NOT NULL,
    started_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (organization_id, delivery_date)
);

ALTER TABLE auto_order_settings ENABLE ROW LEVEL SECURITY;
ALTER TABLE auto_order_settings FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON auto_order_settings
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE auto_order_offers ENABLE ROW LEVEL SECURITY;
ALTER TABLE auto_order_offers FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON auto_order_offers
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE auto_order_rounds ENABLE ROW LEVEL SECURITY;
ALTER TABLE auto_order_rounds FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON auto_order_rounds
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
