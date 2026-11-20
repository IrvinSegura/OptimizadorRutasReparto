-- Suggestions learned from past visits that a person chose not to apply: hidden while what is learned stays close
CREATE TABLE dismissed_suggestions (
    organization_id UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    kind            TEXT        NOT NULL,
    subject_id      UUID        NOT NULL,
    -- The value that was suggested when it was dismissed, e.g. seconds of service
    suggested_value BIGINT      NOT NULL,
    dismissed_by    UUID        NOT NULL,
    dismissed_at    TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (organization_id, kind, subject_id),
    CONSTRAINT dismissed_suggestions_kind_check CHECK (kind IN ('SERVICE_TIME'))
);

ALTER TABLE dismissed_suggestions ENABLE ROW LEVEL SECURITY;
ALTER TABLE dismissed_suggestions FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_isolation ON dismissed_suggestions
    USING (organization_id = current_organization_id())
    WITH CHECK (organization_id = current_organization_id());
