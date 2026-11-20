-- A "the truck is coming" notice that waited in the queue (retries, an outage) and whose stop closed meanwhile is
-- dropped instead of sent: telling a customer they are next after the delivery only confuses them.
ALTER TABLE notifications DROP CONSTRAINT notifications_status_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_status_check CHECK (status IN ('QUEUED', 'SENT', 'DELIVERED',
    'READ', 'FAILED', 'SKIPPED'));
