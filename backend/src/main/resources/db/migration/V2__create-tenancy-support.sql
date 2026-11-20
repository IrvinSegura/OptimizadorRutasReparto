-- PostGIS stores customer locations, depots, zones and GPS traces, and answers distance and containment queries
CREATE EXTENSION IF NOT EXISTS postgis;

-- The organization the current transaction runs for, set by the application at the start of every transaction.
-- Empty or unset means none: policies then match no rows, so a missing binding fails closed.
CREATE FUNCTION current_organization_id() RETURNS UUID
    LANGUAGE sql
    STABLE
    PARALLEL SAFE
AS $$
SELECT NULLIF(current_setting('app.organization_id', true), '')::UUID
$$;
