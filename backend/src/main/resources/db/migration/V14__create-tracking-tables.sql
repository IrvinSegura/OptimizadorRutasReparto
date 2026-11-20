-- GPS from the drivers' phones, the last position of each route and the current estimate of every stop's arrival.
-- Routes and stops belong to dispatch, so they are not foreign keys here.

-- About 144,000 points a day for 40 vehicles: partitioned by month so old months are dropped whole instead of
-- deleted row by row. Row-level security applies to queries through this parent table; each partition also gets it,
-- so nothing reaches another organization's points even by naming a partition.
CREATE TABLE location_pings (
    organization_id UUID                   NOT NULL,
    route_id        UUID                   NOT NULL,
    recorded_at     TIMESTAMPTZ            NOT NULL,
    received_at     TIMESTAMPTZ            NOT NULL,
    point           GEOGRAPHY(Point, 4326) NOT NULL,
    accuracy_m      REAL,
    speed_mps       REAL,
    heading         REAL,
    battery_pct     SMALLINT,
    CONSTRAINT location_pings_accuracy_check CHECK (accuracy_m >= 0),
    CONSTRAINT location_pings_battery_check CHECK (battery_pct BETWEEN 0 AND 100)
) PARTITION BY RANGE (recorded_at);

CREATE INDEX location_pings_route_idx ON location_pings (route_id, recorded_at);

ALTER TABLE location_pings ENABLE ROW LEVEL SECURITY;
ALTER TABLE location_pings FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON location_pings
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

-- The application role owns no table and cannot create partitions; these functions run as the schema owner and do
-- only this. A month's partition is named location_pings_yYYYYmMM; the owner's default privileges give the
-- application role access to it.
CREATE FUNCTION create_location_pings_partition(in_month DATE) RETURNS VOID
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = public
AS $$
DECLARE
    first_day DATE := date_trunc('month', in_month)::DATE;
    child_table TEXT := format('location_pings_y%sm%s', to_char(first_day, 'YYYY'), to_char(first_day, 'MM'));
BEGIN
    IF to_regclass(child_table) IS NOT NULL THEN
        RETURN;
    END IF;
    EXECUTE format('CREATE TABLE %I PARTITION OF location_pings FOR VALUES FROM (%L) TO (%L)', child_table,
        first_day, (first_day + INTERVAL '1 month')::DATE);
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', child_table);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', child_table);
    EXECUTE format('CREATE POLICY organization_isolation ON %I USING (organization_id = current_organization_id()) '
        || 'WITH CHECK (organization_id = current_organization_id())', child_table);
END
$$;

-- Drops the months that ended before the given day
CREATE FUNCTION drop_location_pings_partitions_before(cutoff DATE) RETURNS INT
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = public
AS $$
DECLARE
    child RECORD;
    dropped INT := 0;
BEGIN
    FOR child IN
        SELECT c.relname
        FROM pg_inherits i
        JOIN pg_class c ON c.oid = i.inhrelid
        JOIN pg_class p ON p.oid = i.inhparent
        WHERE p.relname = 'location_pings' AND c.relname ~ '^location_pings_y[0-9]{4}m[0-9]{2}$'
    LOOP
        IF (to_date(substr(child.relname, 17, 4) || substr(child.relname, 22, 2), 'YYYYMM')
                + INTERVAL '1 month')::DATE <= cutoff THEN
            EXECUTE format('DROP TABLE %I', child.relname);
            dropped := dropped + 1;
        END IF;
    END LOOP;
    RETURN dropped;
END
$$;

REVOKE ALL ON FUNCTION create_location_pings_partition(DATE) FROM PUBLIC;
REVOKE ALL ON FUNCTION drop_location_pings_partitions_before(DATE) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${appRole}') THEN
        EXECUTE format('GRANT EXECUTE ON FUNCTION create_location_pings_partition(DATE) TO %I', '${appRole}');
        EXECUTE format('GRANT EXECUTE ON FUNCTION drop_location_pings_partitions_before(DATE) TO %I', '${appRole}');
    END IF;
END
$$;

-- This month and the next two exist from the start; a daily job keeps creating the ones ahead
SELECT create_location_pings_partition(CURRENT_DATE);
SELECT create_location_pings_partition((CURRENT_DATE + INTERVAL '1 month')::DATE);
SELECT create_location_pings_partition((CURRENT_DATE + INTERVAL '2 months')::DATE);

CREATE TABLE vehicle_last_positions (
    route_id        UUID                   PRIMARY KEY,
    organization_id UUID                   NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    service_date    DATE                   NOT NULL,
    recorded_at     TIMESTAMPTZ            NOT NULL,
    point           GEOGRAPHY(Point, 4326) NOT NULL,
    accuracy_m      REAL,
    speed_mps       REAL,
    heading         REAL,
    battery_pct     SMALLINT
);

CREATE INDEX vehicle_last_positions_day_idx ON vehicle_last_positions (organization_id, service_date);

CREATE TABLE stop_etas (
    stop_id         UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    route_id        UUID        NOT NULL,
    eta             TIMESTAMPTZ NOT NULL,
    computed_at     TIMESTAMPTZ NOT NULL,
    source          TEXT        NOT NULL,
    CONSTRAINT stop_etas_source_check CHECK (source IN ('PLAN', 'GPS'))
);

CREATE INDEX stop_etas_route_idx ON stop_etas (route_id);

ALTER TABLE vehicle_last_positions ENABLE ROW LEVEL SECURITY;
ALTER TABLE vehicle_last_positions FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON vehicle_last_positions
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE stop_etas ENABLE ROW LEVEL SECURITY;
ALTER TABLE stop_etas FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON stop_etas
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
