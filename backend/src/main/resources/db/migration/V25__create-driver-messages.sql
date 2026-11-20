-- The office and each driver talk about the day in one general conversation per driver and day, apart from the
-- threads about incidents. The phone gives each message its id, so a message sent again after losing signal is stored
-- once
CREATE TABLE driver_messages (
    id              UUID        PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    driver_id       UUID        NOT NULL,
    service_date    DATE        NOT NULL,
    author          TEXT        NOT NULL,
    author_id       UUID        NOT NULL,
    body            TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT driver_messages_author_check CHECK (author IN ('OFFICE', 'DRIVER')),
    CONSTRAINT driver_messages_body_check CHECK (length(body) BETWEEN 1 AND 1000)
);

CREATE INDEX driver_messages_conversation_idx ON driver_messages (organization_id, driver_id, service_date,
    created_at);
CREATE INDEX driver_messages_day_idx ON driver_messages (organization_id, service_date);

ALTER TABLE driver_messages ENABLE ROW LEVEL SECURITY;
ALTER TABLE driver_messages FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON driver_messages
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
