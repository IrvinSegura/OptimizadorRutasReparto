-- Where the driver really was when recording each delivery's proof, kept with the facts so the GPS retention does not
-- erase what places are learned from
ALTER TABLE stop_facts ADD COLUMN proof_point GEOGRAPHY(Point, 4326);

-- Dismissed suggestions now include a place's point: what was suggested is kept as coordinates
ALTER TABLE dismissed_suggestions DROP CONSTRAINT dismissed_suggestions_kind_check;
ALTER TABLE dismissed_suggestions ADD CONSTRAINT dismissed_suggestions_kind_check
    CHECK (kind IN ('SERVICE_TIME', 'LOCATION'));
ALTER TABLE dismissed_suggestions ADD COLUMN suggested_latitude DOUBLE PRECISION;
ALTER TABLE dismissed_suggestions ADD COLUMN suggested_longitude DOUBLE PRECISION;
