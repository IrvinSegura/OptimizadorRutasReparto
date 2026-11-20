-- Soft wishes a location can carry into planning (the driver it prefers and the hours it would rather receive) and
-- the zones where some vehicle types may not drive, all day or during some hours.

ALTER TABLE customer_locations
    ADD COLUMN preferred_driver_id     UUID,
    ADD COLUMN preferred_window_opens  TIME,
    ADD COLUMN preferred_window_closes TIME,
    ADD CONSTRAINT customer_locations_preferred_driver_fkey FOREIGN KEY (organization_id, preferred_driver_id)
        REFERENCES drivers (organization_id, id),
    ADD CONSTRAINT customer_locations_preferred_window_check CHECK (
        (preferred_window_opens IS NULL AND preferred_window_closes IS NULL)
        OR preferred_window_opens < preferred_window_closes);

-- restricted_from = restricted_to (both null) means the whole day; from > to spans midnight
CREATE TABLE restricted_zones (
    id                    UUID                      PRIMARY KEY,
    organization_id       UUID                      NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name                  TEXT                      NOT NULL,
    area                  GEOGRAPHY(Polygon, 4326)  NOT NULL,
    blocked_vehicle_types TEXT[]                    NOT NULL,
    restricted_from       TIME,
    restricted_to         TIME,
    created_at            TIMESTAMPTZ               NOT NULL,
    updated_at            TIMESTAMPTZ               NOT NULL,
    archived_at           TIMESTAMPTZ,
    CONSTRAINT restricted_zones_name_check CHECK (length(name) BETWEEN 1 AND 80),
    CONSTRAINT restricted_zones_types_check CHECK (
        cardinality(blocked_vehicle_types) > 0
        AND blocked_vehicle_types <@ ARRAY['MOTORCYCLE', 'VAN', 'TRUCK_3_5T', 'TRUCK_10T']),
    CONSTRAINT restricted_zones_hours_check CHECK (
        (restricted_from IS NULL AND restricted_to IS NULL)
        OR (restricted_from IS NOT NULL AND restricted_to IS NOT NULL AND restricted_from <> restricted_to))
);

CREATE INDEX restricted_zones_area_idx ON restricted_zones USING GIST (area) WHERE archived_at IS NULL;

ALTER TABLE restricted_zones ENABLE ROW LEVEL SECURITY;
ALTER TABLE restricted_zones FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON restricted_zones
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());

ALTER TABLE planning_scenarios DROP CONSTRAINT planning_scenarios_profile_check;
ALTER TABLE planning_scenarios ADD CONSTRAINT planning_scenarios_profile_check CHECK (
    weight_profile IN ('BALANCED', 'FEWER_VEHICLES', 'FEWER_KILOMETERS', 'STRICT_PUNCTUALITY', 'EVEN_WORKDAYS'));
