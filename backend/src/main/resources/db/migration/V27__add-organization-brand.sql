-- The organization's own look on the customer's tracking page: its color and its logo.

-- A hex color such as #1a56db; null keeps the platform's blue
ALTER TABLE organizations ADD COLUMN brand_color TEXT;
ALTER TABLE organizations ADD CONSTRAINT organizations_brand_color_check
    CHECK (brand_color ~ '^#[0-9a-f]{6}$');

-- Where the logo lives in object storage; a new key on every upload so no cache shows the old one
ALTER TABLE organizations ADD COLUMN logo_key TEXT;
