-- #691: системный аккаунт @spiritus (kind=SYSTEM), объявления администратора, ограничитель справки.
-- password_hash='!' не совпадает ни с одним хешем: войти под аккаунтом нельзя.
INSERT INTO users (id, username, display_name, password_hash, role, kind, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000001', 'spiritus', 'Spiritus', '!', 'USER', 'SYSTEM', now(), now())
ON CONFLICT DO NOTHING;

CREATE TABLE system_announcements (
    key        VARCHAR(128) PRIMARY KEY,
    text       TEXT NOT NULL,
    created_by UUID REFERENCES users (id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE system_help_replies (
    user_id      UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    last_sent_at TIMESTAMPTZ NOT NULL
);
