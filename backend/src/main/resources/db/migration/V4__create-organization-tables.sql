-- Organizations are the tenants. This table and the memberships have no row-level security on purpose: they are read
-- before an organization is known (sign-in, choosing an organization), and the application always filters them by the
-- id it was given. Everything an organization owns lives in tables with row-level security, starting with its settings.
CREATE TABLE organizations (
    id         UUID        PRIMARY KEY,
    name       TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT organizations_name_check CHECK (length(name) BETWEEN 1 AND 80)
);

CREATE TABLE organization_members (
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    user_id         UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role            TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (organization_id, user_id),
    CONSTRAINT organization_members_role_check CHECK (role IN ('OWNER', 'ADMIN', 'DISPATCHER', 'VIEWER'))
);

CREATE INDEX organization_members_user_idx ON organization_members (user_id);

-- One owner per organization, enforced by the database too
CREATE UNIQUE INDEX organization_members_one_owner_idx ON organization_members (organization_id) WHERE role = 'OWNER';

-- How each organization operates. Money in cents of the currency; the checks mirror OrganizationSettings.
CREATE TABLE organization_settings (
    organization_id         UUID        PRIMARY KEY REFERENCES organizations (id) ON DELETE CASCADE,
    time_zone               TEXT        NOT NULL,
    currency                TEXT        NOT NULL,
    locale                  TEXT        NOT NULL,
    capacity_dimensions     TEXT[]      NOT NULL,
    cost_per_km             BIGINT      NOT NULL,
    cost_per_hour           BIGINT      NOT NULL,
    vehicle_fixed_cost      BIGINT      NOT NULL,
    geofence_radius_m       INT         NOT NULL,
    window_tolerance_min    INT         NOT NULL,
    require_photo           BOOLEAN     NOT NULL,
    require_signature       BOOLEAN     NOT NULL,
    cash_on_delivery        BOOLEAN     NOT NULL,
    location_retention_days INT         NOT NULL,
    updated_at              TIMESTAMPTZ NOT NULL,
    CONSTRAINT organization_settings_currency_check CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT organization_settings_dimensions_check CHECK (
        cardinality(capacity_dimensions) BETWEEN 1 AND 4
        AND capacity_dimensions <@ ARRAY['WEIGHT', 'VOLUME', 'BOXES', 'PALLETS', 'UNITS']),
    CONSTRAINT organization_settings_costs_check CHECK (
        cost_per_km BETWEEN 0 AND 100000000
        AND cost_per_hour BETWEEN 0 AND 100000000
        AND vehicle_fixed_cost BETWEEN 0 AND 100000000),
    CONSTRAINT organization_settings_geofence_check CHECK (geofence_radius_m BETWEEN 50 AND 2000),
    CONSTRAINT organization_settings_tolerance_check CHECK (window_tolerance_min BETWEEN 0 AND 120),
    CONSTRAINT organization_settings_retention_check CHECK (location_retention_days BETWEEN 7 AND 365)
);

-- FORCE applies the policy to the table owner too; the application role owns nothing, so it is always subject to it
ALTER TABLE organization_settings ENABLE ROW LEVEL SECURITY;
ALTER TABLE organization_settings FORCE ROW LEVEL SECURITY;

CREATE POLICY organization_isolation ON organization_settings
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
