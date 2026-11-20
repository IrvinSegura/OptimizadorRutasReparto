-- Travel time and distance between two places, as the routing engine answered. Shared by every organization on
-- purpose: keys are coordinates rounded to 5 decimals (about 1 m) and nothing else, so no customer data is stored and
-- no row-level security applies. A new map version or profile starts a fresh set of rows.
CREATE TABLE travel_legs_cache (
    engine      TEXT        NOT NULL,
    profile     TEXT        NOT NULL,
    map_version TEXT        NOT NULL,
    from_key    TEXT        NOT NULL,
    to_key      TEXT        NOT NULL,
    seconds     BIGINT      NOT NULL,
    meters      BIGINT      NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (engine, profile, map_version, from_key, to_key),
    CONSTRAINT travel_legs_cache_values_check CHECK (seconds >= 0 AND meters >= 0)
);
