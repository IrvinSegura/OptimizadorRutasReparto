-- What each vehicle burns and how much, to estimate the CO2 of its routes. Existing vehicles get the usual
-- consumption of their type, which the dispatcher can correct.
ALTER TABLE vehicles ADD COLUMN fuel_type TEXT;
ALTER TABLE vehicles ADD COLUMN fuel_per_100_km NUMERIC(6, 2);

UPDATE vehicles SET fuel_type = CASE type WHEN 'MOTORCYCLE' THEN 'GASOLINE' WHEN 'VAN' THEN 'GASOLINE' ELSE 'DIESEL' END,
    fuel_per_100_km = CASE type WHEN 'MOTORCYCLE' THEN 3.5 WHEN 'VAN' THEN 12 WHEN 'TRUCK_3_5T' THEN 16 ELSE 28 END;

ALTER TABLE vehicles ALTER COLUMN fuel_type SET NOT NULL;
ALTER TABLE vehicles ALTER COLUMN fuel_per_100_km SET NOT NULL;
ALTER TABLE vehicles ADD CONSTRAINT vehicles_fuel_type_check CHECK (
    fuel_type IN ('DIESEL', 'GASOLINE', 'LPG', 'ELECTRIC'));
ALTER TABLE vehicles ADD CONSTRAINT vehicles_fuel_per_100_km_check CHECK (
    fuel_per_100_km > 0 AND fuel_per_100_km <= 200);

-- CO2 of a finished route: its kilometers (odometer, GPS or plan) at the vehicle's grams per km of that day's plan
ALTER TABLE route_facts ADD COLUMN co2_grams BIGINT;

ALTER TABLE planning_scenarios DROP CONSTRAINT planning_scenarios_profile_check;
ALTER TABLE planning_scenarios ADD CONSTRAINT planning_scenarios_profile_check CHECK (
    weight_profile IN ('BALANCED', 'FEWER_VEHICLES', 'FEWER_KILOMETERS', 'STRICT_PUNCTUALITY', 'EVEN_WORKDAYS',
        'LOWER_EMISSIONS'));
