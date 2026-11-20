-- PostgreSQL regular expressions allow at most 255 repetitions, so the V15 name check failed on every insert.
-- The length now has its own check.
ALTER TABLE notification_templates DROP CONSTRAINT notification_templates_name_check;
ALTER TABLE notification_templates ADD CONSTRAINT notification_templates_name_check
    CHECK (whatsapp_template ~ '^[a-z0-9_]+$' AND length(whatsapp_template) BETWEEN 1 AND 512);
