-- Short references for the orders reps take: one counter per company and delivery day, so the office reads
-- PV-261116-007 instead of the visit's id. Retries are already caught by sales_actions and the reference is kept on
-- the visit, so the number only has to be unique.
CREATE TABLE sales_order_numbers (
    organization_id UUID    NOT NULL,
    delivery_date   DATE    NOT NULL,
    last_number     INTEGER NOT NULL CHECK (last_number > 0),
    PRIMARY KEY (organization_id, delivery_date)
);

ALTER TABLE sales_order_numbers ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_order_numbers FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON sales_order_numbers
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
