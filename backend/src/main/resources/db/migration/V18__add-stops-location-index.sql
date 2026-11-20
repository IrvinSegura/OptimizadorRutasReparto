-- The tracking page lists a customer's other deliveries, by place
CREATE INDEX stops_location_idx ON stops (organization_id, location_id);
