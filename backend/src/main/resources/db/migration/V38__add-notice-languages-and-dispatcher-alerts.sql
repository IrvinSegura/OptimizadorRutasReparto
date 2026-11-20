-- Notices in the customer's language, a new notice when the estimate moves a lot, and alerts sent to the dispatcher's
-- WhatsApp or email.

-- The language a customer reads notices in; Spanish unless someone says otherwise
ALTER TABLE customers ADD COLUMN language TEXT NOT NULL DEFAULT 'es';
ALTER TABLE customers ADD CONSTRAINT customers_language_check CHECK (language IN ('es', 'en'));

-- A template per kind and language: existing ones are the Spanish ones
ALTER TABLE notification_templates ADD COLUMN language TEXT NOT NULL DEFAULT 'es';
ALTER TABLE notification_templates ADD CONSTRAINT notification_templates_notice_language_check
    CHECK (language IN ('es', 'en'));
ALTER TABLE notification_templates DROP CONSTRAINT notification_templates_pkey;
ALTER TABLE notification_templates ADD PRIMARY KEY (organization_id, kind, language);
ALTER TABLE notification_templates DROP CONSTRAINT notification_templates_kind_check;
ALTER TABLE notification_templates ADD CONSTRAINT notification_templates_kind_check CHECK (kind IN ('ROUTE_STARTED',
    'NEXT_STOP', 'DELIVERED', 'FAILED', 'OFFICE_REPLY', 'ETA_CHANGED', 'DISPATCH_ALERT'));

-- A dispatcher alert is a notice too; its stop_id is the alert's id, so it never shows in a stop's history
ALTER TABLE notifications DROP CONSTRAINT notifications_kind_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_kind_check CHECK (kind IN ('ROUTE_STARTED', 'NEXT_STOP',
    'DELIVERED', 'FAILED', 'OFFICE_REPLY', 'ETA_CHANGED', 'DISPATCH_ALERT'));

-- Where alerts go besides the panel: a WhatsApp number and an email address, each optional
ALTER TABLE notification_settings ADD COLUMN alert_whatsapp TEXT;
ALTER TABLE notification_settings ADD COLUMN alert_email TEXT;
ALTER TABLE notification_settings ADD CONSTRAINT notification_settings_alert_whatsapp_check
    CHECK (length(alert_whatsapp) <= 20);
ALTER TABLE notification_settings ADD CONSTRAINT notification_settings_alert_email_check
    CHECK (length(alert_email) <= 254);
