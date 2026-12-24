-- #504: контакты пользователя (отдельно от contact_overrides).
CREATE TABLE user_contacts (
    owner_id   UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    contact_id UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (owner_id, contact_id)
);
CREATE INDEX idx_user_contacts_owner ON user_contacts (owner_id);
