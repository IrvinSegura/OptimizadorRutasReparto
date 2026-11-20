-- Orders and the history of their states. Demand and pickup are aligned with the organization's capacity dimensions,
-- in base units (g, cm3, pieces); money in cents. The customer and location belong to the customers module, so they
-- are not foreign keys here: the application checks them when the order is saved.
CREATE TABLE orders (
    id               UUID        PRIMARY KEY,
    organization_id  UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    external_ref     TEXT,
    customer_id      UUID        NOT NULL,
    location_id      UUID        NOT NULL,
    service_date     DATE        NOT NULL,
    kind             TEXT        NOT NULL,
    priority         TEXT        NOT NULL,
    demand           BIGINT[]    NOT NULL,
    pickup           BIGINT[]    NOT NULL,
    window_opens     TIME,
    window_closes    TIME,
    required_skills  TEXT[]      NOT NULL DEFAULT '{}',
    amount_due_cents BIGINT,
    currency         TEXT,
    notes            TEXT,
    status           TEXT        NOT NULL,
    version          INT         NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    updated_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT orders_organization_id_key UNIQUE (organization_id, id),
    CONSTRAINT orders_external_ref_check CHECK (length(external_ref) BETWEEN 1 AND 60),
    CONSTRAINT orders_kind_check CHECK (kind IN ('DELIVERY', 'PICKUP', 'DELIVERY_AND_RETURN')),
    CONSTRAINT orders_priority_check CHECK (priority IN ('NORMAL', 'HIGH', 'MUST_DELIVER')),
    CONSTRAINT orders_status_check CHECK (status IN ('PENDING', 'PLANNED', 'IN_TRANSIT', 'DELIVERED',
        'PARTIALLY_DELIVERED', 'FAILED', 'CANCELLED')),
    CONSTRAINT orders_quantities_check CHECK (
        cardinality(demand) BETWEEN 1 AND 4
        AND cardinality(pickup) = cardinality(demand)
        AND 0 <= ALL (demand)
        AND 0 <= ALL (pickup)),
    CONSTRAINT orders_window_check CHECK (
        (window_opens IS NULL AND window_closes IS NULL) OR window_opens < window_closes),
    CONSTRAINT orders_skills_check CHECK (required_skills <@ ARRAY['REFRIGERATED', 'LIFTGATE', 'SMALL_ACCESS']),
    CONSTRAINT orders_amount_check CHECK (
        amount_due_cents IS NULL OR (amount_due_cents BETWEEN 0 AND 10000000000 AND currency ~ '^[A-Z]{3}$')),
    CONSTRAINT orders_notes_check CHECK (length(notes) <= 500)
);

-- The ERP's reference makes imports and integrations idempotent
CREATE UNIQUE INDEX orders_external_ref_idx ON orders (organization_id, external_ref) WHERE external_ref IS NOT NULL;
-- The day's orders by state: what planning and the orders list read most
CREATE INDEX orders_day_idx ON orders (organization_id, service_date, status);
CREATE INDEX orders_customer_idx ON orders (organization_id, customer_id, service_date);

CREATE TABLE order_status_history (
    id              BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    organization_id UUID        NOT NULL,
    order_id        UUID        NOT NULL,
    from_status     TEXT,
    to_status       TEXT        NOT NULL,
    cause           TEXT        NOT NULL,
    at              TIMESTAMPTZ NOT NULL,
    CONSTRAINT order_status_history_order_fkey FOREIGN KEY (organization_id, order_id)
        REFERENCES orders (organization_id, id) ON DELETE CASCADE
);

CREATE INDEX order_status_history_order_idx ON order_status_history (order_id, at);

ALTER TABLE orders ENABLE ROW LEVEL SECURITY;
ALTER TABLE orders FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON orders
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE order_status_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE order_status_history FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON order_status_history
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
