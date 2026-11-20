-- A demand forecast is dismissed for one day: suggested_value keeps that day, as days since 1970-01-01, so the place
-- shows again on the next day it is expected
ALTER TABLE dismissed_suggestions DROP CONSTRAINT dismissed_suggestions_kind_check;
ALTER TABLE dismissed_suggestions ADD CONSTRAINT dismissed_suggestions_kind_check
    CHECK (kind IN ('SERVICE_TIME', 'LOCATION', 'DEMAND'));
