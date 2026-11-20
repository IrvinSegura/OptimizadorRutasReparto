-- The nightly cleanup deletes legs computed long ago; without this index it would read the whole cache.
-- CONCURRENTLY keeps inserts into the cache running during the build. Flyway runs this script outside a
-- transaction because it holds only this statement: keep it alone in this file.
CREATE INDEX CONCURRENTLY travel_legs_cache_created_idx ON travel_legs_cache (created_at);
