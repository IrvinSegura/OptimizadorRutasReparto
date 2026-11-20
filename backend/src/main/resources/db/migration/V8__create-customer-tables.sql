-- Customers (stores) and the places they receive deliveries. Every table is owned by an organization and isolated by
-- row-level security. Foreign keys inside the module include organization_id, so a row can never point at another
-- organization's row even if its id is known (foreign key checks do not apply row-level security).
CREATE TABLE customers (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    code            TEXT        NOT NULL,
    name            TEXT        NOT NULL,
    contact_name    TEXT,
    phone           TEXT,
    email           TEXT,
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    archived_at     TIMESTAMPTZ,
    CONSTRAINT customers_organization_id_key UNIQUE (organization_id, id),
    CONSTRAINT customers_code_check CHECK (length(code) BETWEEN 1 AND 40),
    CONSTRAINT customers_name_check CHECK (length(name) BETWEEN 1 AND 120)
);

-- The code is how imports and the ERP find a customer again; an archived customer frees its code
CREATE UNIQUE INDEX customers_code_idx ON customers (organization_id, code) WHERE archived_at IS NULL;
CREATE INDEX customers_name_idx ON customers (organization_id, name) WHERE archived_at IS NULL;

CREATE TABLE customer_locations (
    id                 UUID                   PRIMARY KEY,
    organization_id    UUID                   NOT NULL,
    customer_id        UUID                   NOT NULL,
    label              TEXT                   NOT NULL,
    address_line       TEXT                   NOT NULL,
    neighborhood       TEXT,
    postal_code        TEXT,
    city               TEXT,
    state              TEXT,
    point              GEOGRAPHY(Point, 4326),
    geocode_status     TEXT                   NOT NULL,
    geocode_confidence DOUBLE PRECISION,
    service_seconds    INT                    NOT NULL,
    access_notes       TEXT,
    required_skills    TEXT[]                 NOT NULL DEFAULT '{}',
    created_at         TIMESTAMPTZ            NOT NULL,
    updated_at         TIMESTAMPTZ            NOT NULL,
    archived_at        TIMESTAMPTZ,
    CONSTRAINT customer_locations_organization_id_key UNIQUE (organization_id, id),
    CONSTRAINT customer_locations_customer_fkey FOREIGN KEY (organization_id, customer_id)
        REFERENCES customers (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT customer_locations_status_check CHECK (geocode_status IN ('CONFIRMED', 'NEEDS_REVIEW')),
    CONSTRAINT customer_locations_confirmed_point_check CHECK (geocode_status <> 'CONFIRMED' OR point IS NOT NULL),
    CONSTRAINT customer_locations_confidence_check CHECK (geocode_confidence BETWEEN 0 AND 1),
    CONSTRAINT customer_locations_service_check CHECK (service_seconds BETWEEN 60 AND 14400),
    CONSTRAINT customer_locations_skills_check CHECK (
        required_skills <@ ARRAY['REFRIGERATED', 'LIFTGATE', 'SMALL_ACCESS'])
);

CREATE INDEX customer_locations_customer_idx ON customer_locations (customer_id, created_at);
CREATE INDEX customer_locations_review_idx ON customer_locations (organization_id, created_at)
    WHERE geocode_status = 'NEEDS_REVIEW' AND archived_at IS NULL;
CREATE INDEX customer_locations_point_idx ON customer_locations USING gist (point);

-- The hours a location receives on each ISO weekday (1 is Monday); several windows a day are allowed
CREATE TABLE location_time_windows (
    organization_id UUID     NOT NULL,
    location_id     UUID     NOT NULL,
    weekday         SMALLINT NOT NULL,
    opens           TIME     NOT NULL,
    closes          TIME     NOT NULL,
    PRIMARY KEY (location_id, weekday, opens),
    CONSTRAINT location_time_windows_location_fkey FOREIGN KEY (organization_id, location_id)
        REFERENCES customer_locations (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT location_time_windows_weekday_check CHECK (weekday BETWEEN 1 AND 7),
    CONSTRAINT location_time_windows_order_check CHECK (opens < closes)
);

ALTER TABLE customers ENABLE ROW LEVEL SECURITY;
ALTER TABLE customers FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON customers
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE customer_locations ENABLE ROW LEVEL SECURITY;
ALTER TABLE customer_locations FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON customer_locations
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE location_time_windows ENABLE ROW LEVEL SECURITY;
ALTER TABLE location_time_windows FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON location_time_windows
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
