-- People in the field are drivers or sales reps. A sales rep visits stores to take orders: they share the drivers'
-- shifts, phones and PIN, but never drive a truck of a delivery plan. The home depot is where a rep starts and ends
-- the day; drivers start where their vehicle loads, so they leave it empty.
ALTER TABLE drivers ADD COLUMN work_role TEXT NOT NULL DEFAULT 'DRIVER';
ALTER TABLE drivers ADD COLUMN home_depot_id UUID;
ALTER TABLE drivers ADD CONSTRAINT drivers_work_role_check CHECK (work_role IN ('DRIVER', 'SALES_REP'));
ALTER TABLE drivers ADD CONSTRAINT drivers_home_depot_fkey FOREIGN KEY (organization_id, home_depot_id)
    REFERENCES depots (organization_id, id);
-- A sales rep has no truck of their own
ALTER TABLE drivers ADD CONSTRAINT drivers_sales_rep_vehicle_check
    CHECK (work_role = 'DRIVER' OR default_vehicle_id IS NULL);
