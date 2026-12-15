-- Пользователи: системная роль
ALTER TABLE users ADD COLUMN role VARCHAR(16) NOT NULL DEFAULT 'USER';

-- Сессии устройств (заменяют refresh_tokens)
CREATE TABLE user_sessions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    device_name VARCHAR(128),
    user_agent VARCHAR(255),
    ip_address VARCHAR(45),
    refresh_token_hash TEXT NOT NULL,
    last_activity_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_user_sessions_hash ON user_sessions(refresh_token_hash);
CREATE INDEX idx_user_sessions_user ON user_sessions(user_id);
DROP TABLE refresh_tokens;

-- Папки чатов
CREATE TABLE chat_folders (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    title VARCHAR(64) NOT NULL,
    color VARCHAR(16),
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_chat_folders_user ON chat_folders(user_id);

-- Системные настройки (singleton)
CREATE TABLE system_settings (
    id UUID PRIMARY KEY,
    key VARCHAR(64) NOT NULL UNIQUE,
    max_upload_size_mb INTEGER NOT NULL,
    updated_by UUID REFERENCES users(id),
    updated_at TIMESTAMPTZ
);

-- Чаты: allowComments только для каналов
ALTER TABLE chats ADD COLUMN allow_comments BOOLEAN NOT NULL DEFAULT FALSE;

-- Участники: папка чата пользователя
ALTER TABLE chat_participants ADD COLUMN chat_folder_id UUID REFERENCES chat_folders(id);

-- Сообщения: комментарии и пересылка, тело может быть пустым
ALTER TABLE messages ALTER COLUMN body DROP NOT NULL;
ALTER TABLE messages ADD COLUMN parent_message_id UUID REFERENCES messages(id);
ALTER TABLE messages ADD COLUMN forwarded_from_message_id UUID REFERENCES messages(id);
ALTER TABLE messages ADD COLUMN forwarded_from_user_id UUID REFERENCES users(id);
ALTER TABLE messages ADD COLUMN forwarded_from_nickname VARCHAR(64);

-- Вложения: вид и длительность
ALTER TABLE attachments ADD COLUMN kind VARCHAR(24) NOT NULL DEFAULT 'DOCUMENT';
ALTER TABLE attachments ADD COLUMN duration_sec INTEGER;
