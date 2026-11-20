-- Drivers' phones. A dispatcher creates a one-time activation link; the driver opens it on the phone and sets a PIN,
-- and the phone keeps a device secret. Signing in then takes the device secret and the PIN together. Only hashes are
-- stored: SHA-256 for the random activation token and device secret, BCrypt for the PIN. The activation token and the
-- sign-in both carry the organization id, so the row is found under row-level security like any other.
CREATE TABLE driver_devices (
    id                    UUID        PRIMARY KEY,
    organization_id       UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    driver_id             UUID        NOT NULL,
    name                  TEXT,
    activation_hash       BYTEA,
    activation_expires_at TIMESTAMPTZ,
    secret_hash           BYTEA,
    pin_hash              TEXT,
    failed_pin_attempts   INT         NOT NULL DEFAULT 0,
    locked_until          TIMESTAMPTZ,
    activated_at          TIMESTAMPTZ,
    last_seen_at          TIMESTAMPTZ,
    revoked_at            TIMESTAMPTZ,
    created_by            UUID        NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL,
    CONSTRAINT driver_devices_driver_fkey FOREIGN KEY (organization_id, driver_id)
        REFERENCES drivers (organization_id, id) ON DELETE CASCADE,
    CONSTRAINT driver_devices_activation_key UNIQUE (activation_hash),
    CONSTRAINT driver_devices_name_check CHECK (length(name) <= 60),
    -- Pending until activated: then it has a secret and a PIN and the one-time link is gone
    CONSTRAINT driver_devices_state_check CHECK (
        (activated_at IS NULL AND activation_hash IS NOT NULL AND activation_expires_at IS NOT NULL)
        OR (activated_at IS NOT NULL AND activation_hash IS NULL AND secret_hash IS NOT NULL AND pin_hash IS NOT NULL))
);

CREATE INDEX driver_devices_driver_idx ON driver_devices (organization_id, driver_id);

ALTER TABLE driver_devices ENABLE ROW LEVEL SECURITY;
ALTER TABLE driver_devices FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON driver_devices
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
