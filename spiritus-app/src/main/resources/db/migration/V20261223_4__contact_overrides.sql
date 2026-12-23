-- #333: своё имя и фото для другого пользователя — видно только владельцу (на всех его устройствах).
CREATE TABLE contact_overrides (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    target_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    display_name VARCHAR(128),
    avatar_storage_key TEXT,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ux_contact_overrides UNIQUE (owner_id, target_id)
);
