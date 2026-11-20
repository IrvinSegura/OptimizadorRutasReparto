-- A vehicle may end its day at another depot than the one it loads at (it sleeps where the driver lives, or feeds
-- a second warehouse). Null returns where it left.
ALTER TABLE vehicles ADD COLUMN return_depot_id UUID;
ALTER TABLE vehicles ADD CONSTRAINT vehicles_return_depot_fkey
    FOREIGN KEY (organization_id, return_depot_id) REFERENCES depots (organization_id, id);
ALTER TABLE vehicles ADD CONSTRAINT vehicles_return_depot_check CHECK (return_depot_id <> depot_id);

-- The route keeps where it ends, as it keeps where it starts: the plan may change after it went out. Null for routes
-- that return to their own depot
ALTER TABLE routes ADD COLUMN return_depot_id UUID;
ALTER TABLE routes ADD COLUMN return_depot_name TEXT;
ALTER TABLE routes ADD COLUMN return_depot_point GEOGRAPHY(Point, 4326);
ALTER TABLE routes ADD CONSTRAINT routes_return_depot_check CHECK (
    (return_depot_id IS NULL AND return_depot_name IS NULL AND return_depot_point IS NULL)
    OR (return_depot_id IS NOT NULL AND return_depot_name IS NOT NULL AND return_depot_point IS NOT NULL));
