-- The areas the operation is split into for reporting (north, downtown, the industrial park): results by zone, and
-- the zone each stop falls in. Unlike restricted zones they keep no vehicle out.
CREATE TABLE delivery_zones (
    id              UUID                     PRIMARY KEY,
    organization_id UUID                     NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name            TEXT                     NOT NULL,
    -- #rrggbb, to tell zones apart on maps and charts
    color           TEXT                     NOT NULL,
    area            GEOGRAPHY(Polygon, 4326) NOT NULL,
    created_at      TIMESTAMPTZ              NOT NULL,
    updated_at      TIMESTAMPTZ              NOT NULL,
    archived_at     TIMESTAMPTZ,
    CONSTRAINT delivery_zones_name_check CHECK (length(name) BETWEEN 1 AND 80),
    CONSTRAINT delivery_zones_color_check CHECK (color ~ '^#[0-9a-f]{6}$')
);

CREATE INDEX delivery_zones_area_idx ON delivery_zones USING GIST (area) WHERE archived_at IS NULL;

ALTER TABLE delivery_zones ENABLE ROW LEVEL SECURITY;
ALTER TABLE delivery_zones FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON delivery_zones
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
