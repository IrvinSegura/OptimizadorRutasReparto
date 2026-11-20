-- Depots, vehicles, drivers with their weekly shifts and the vehicles that go out each day. Isolated by row-level
-- security; foreign keys include organization_id, like the customer tables.
CREATE TABLE depots (
    id              UUID                   PRIMARY KEY,
    organization_id UUID                   NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name            TEXT                   NOT NULL,
    address         TEXT,
    point           GEOGRAPHY(Point, 4326) NOT NULL,
    loading_opens   TIME                   NOT NULL,
    loading_closes  TIME                   NOT NULL,
    created_at      TIMESTAMPTZ            NOT NULL,
    updated_at      TIMESTAMPTZ            NOT NULL,
    archived_at     TIMESTAMPTZ,
    CONSTRAINT depots_organization_id_key UNIQUE (organization_id, id),
    CONSTRAINT depots_name_check CHECK (length(name) BETWEEN 1 AND 80),
    CONSTRAINT depots_loading_check CHECK (loading_opens < loading_closes)
);

-- Capacity is aligned with the organization's capacity dimensions, in base units (g, cm3, pieces). Costs in cents;
-- null uses the organization's default.
CREATE TABLE vehicles (
    id                UUID        PRIMARY KEY,
    organization_id   UUID        NOT NULL,
    name              TEXT        NOT NULL,
    plate             TEXT        NOT NULL,
    type              TEXT        NOT NULL,
    capacity          BIGINT[]    NOT NULL,
    skills            TEXT[]      NOT NULL DEFAULT '{}',
    depot_id          UUID        NOT NULL,
    fixed_cost_cents  BIGINT,
    cost_per_km_cents BIGINT,
    status            TEXT        NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL,
    updated_at        TIMESTAMPTZ NOT NULL,
    archived_at       TIMESTAMPTZ,
    CONSTRAINT vehicles_organization_id_key UNIQUE (organization_id, id),
    CONSTRAINT vehicles_depot_fkey FOREIGN KEY (organization_id, depot_id) REFERENCES depots (organization_id, id),
    CONSTRAINT vehicles_name_check CHECK (length(name) BETWEEN 1 AND 60),
    CONSTRAINT vehicles_plate_check CHECK (length(plate) BETWEEN 1 AND 15 AND plate = upper(plate)),
    CONSTRAINT vehicles_type_check CHECK (type IN ('MOTORCYCLE', 'VAN', 'TRUCK_3_5T', 'TRUCK_10T')),
    CONSTRAINT vehicles_status_check CHECK (status IN ('ACTIVE', 'MAINTENANCE')),
    CONSTRAINT vehicles_capacity_check CHECK (cardinality(capacity) BETWEEN 1 AND 4 AND 0 < ALL (capacity)),
    CONSTRAINT vehicles_skills_check CHECK (skills <@ ARRAY['REFRIGERATED', 'LIFTGATE', 'SMALL_ACCESS']),
    CONSTRAINT vehicles_costs_check CHECK (
        fixed_cost_cents BETWEEN 0 AND 100000000 AND cost_per_km_cents BETWEEN 0 AND 100000000)
);

CREATE UNIQUE INDEX vehicles_plate_idx ON vehicles (organization_id, plate) WHERE archived_at IS NULL;

CREATE TABLE drivers (
    id                 UUID        PRIMARY KEY,
    organization_id    UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    full_name          TEXT        NOT NULL,
    phone              TEXT,
    license_number     TEXT,
    license_expires_on DATE,
    default_vehicle_id UUID,
    max_work_minutes   INT         NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL,
    archived_at        TIMESTAMPTZ,
    CONSTRAINT drivers_organization_id_key UNIQUE (organization_id, id),
    CONSTRAINT drivers_default_vehicle_fkey FOREIGN KEY (organization_id, default_vehicle_id)
        REFERENCES vehicles (organization_id, id),
    CONSTRAINT drivers_name_check CHECK (length(full_name) BETWEEN 1 AND 120),
    CONSTRAINT drivers_max_work_check CHECK (max_work_minutes BETWEEN 60 AND 960)
);

-- One shift per driver and ISO weekday (1 is Monday)
CREATE TABLE driver_shifts (
    organization_id UUID     NOT NULL,
    driver_id       UUID     NOT NULL,
    weekday         SMALLINT NOT NULL,
    starts          TIME     NOT NULL,
    ends            TIME     NOT NULL,
    PRIMARY KEY (driver_id, weekday),
    CONSTRAINT driver_shifts_driver_fkey FOREIGN KEY (organization_id, driver_id)
        REFERENCES drivers (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT driver_shifts_weekday_check CHECK (weekday BETWEEN 1 AND 7),
    CONSTRAINT driver_shifts_order_check CHECK (starts < ends)
);

-- A day someone decided which vehicles go out, even if none does; without a row the shifts propose it
CREATE TABLE availability_days (
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    service_date    DATE        NOT NULL,
    saved_at        TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (organization_id, service_date)
);

CREATE TABLE daily_availability (
    organization_id UUID NOT NULL,
    service_date    DATE NOT NULL,
    vehicle_id      UUID NOT NULL,
    driver_id       UUID,
    starts          TIME NOT NULL,
    ends            TIME NOT NULL,
    notes           TEXT,
    PRIMARY KEY (organization_id, service_date, vehicle_id),
    CONSTRAINT daily_availability_day_fkey FOREIGN KEY (organization_id, service_date)
        REFERENCES availability_days (organization_id, service_date) ON DELETE CASCADE,
    CONSTRAINT daily_availability_vehicle_fkey FOREIGN KEY (organization_id, vehicle_id)
        REFERENCES vehicles (organization_id, id),
    CONSTRAINT daily_availability_driver_fkey FOREIGN KEY (organization_id, driver_id)
        REFERENCES drivers (organization_id, id),
    -- A driver drives one vehicle a day; rows without a driver do not clash
    CONSTRAINT daily_availability_driver_key UNIQUE (organization_id, service_date, driver_id),
    CONSTRAINT daily_availability_order_check CHECK (starts < ends)
);

ALTER TABLE depots ENABLE ROW LEVEL SECURITY;
ALTER TABLE depots FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON depots
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE vehicles ENABLE ROW LEVEL SECURITY;
ALTER TABLE vehicles FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON vehicles
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE drivers ENABLE ROW LEVEL SECURITY;
ALTER TABLE drivers FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON drivers
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE driver_shifts ENABLE ROW LEVEL SECURITY;
ALTER TABLE driver_shifts FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON driver_shifts
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE availability_days ENABLE ROW LEVEL SECURITY;
ALTER TABLE availability_days FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON availability_days
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE daily_availability ENABLE ROW LEVEL SECURITY;
ALTER TABLE daily_availability FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON daily_availability
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
