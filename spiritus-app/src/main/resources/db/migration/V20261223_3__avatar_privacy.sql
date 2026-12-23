-- #332: кто видит фото профиля. NULL/EVERYBODY — все, NOBODY — никто; исключения — privacy_exceptions.
-- avatar_privacy_exceptions — есть ли исключения (быстрый путь без запроса). public_avatar_storage_key — публичное фото:
-- его видят те, кому основное не видно.
ALTER TABLE users ADD COLUMN avatar_privacy VARCHAR(16);
ALTER TABLE users ADD COLUMN avatar_privacy_exceptions BOOLEAN;
ALTER TABLE users ADD COLUMN public_avatar_storage_key TEXT;

CREATE TABLE privacy_exceptions (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    setting VARCHAR(16) NOT NULL,
    mode VARCHAR(8) NOT NULL,
    target_user_id UUID REFERENCES users(id) ON DELETE CASCADE,
    target_chat_id UUID REFERENCES chats(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_privacy_exceptions_owner ON privacy_exceptions (owner_id, setting);
