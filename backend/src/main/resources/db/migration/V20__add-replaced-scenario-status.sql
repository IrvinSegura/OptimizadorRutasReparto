-- A published plan whose routes still in the depot were replaced by a newer plan, while the ones a driver already
-- started stay on the street under it. It is no longer the published plan of the day, so a newer one can be.
ALTER TABLE planning_scenarios DROP CONSTRAINT planning_scenarios_status_check;
ALTER TABLE planning_scenarios ADD CONSTRAINT planning_scenarios_status_check CHECK (
    status IN ('DRAFT', 'SOLVING', 'PUBLISHED', 'REPLACED', 'ARCHIVED'));
