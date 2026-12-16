-- #7/#85: настройки чата на пользователя (mute, закрепление, параметры уведомлений) + закреплённое сообщение.
ALTER TABLE chat_participants
    ADD COLUMN muted_until TIMESTAMPTZ,
    ADD COLUMN pinned_at TIMESTAMPTZ,
    ADD COLUMN notify_preview BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN notify_sound BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN notify_vibrate BOOLEAN NOT NULL DEFAULT TRUE;

-- Одно закреплённое сообщение на чат (показывается в шапке).
CREATE TABLE pinned_messages (
    chat_id UUID PRIMARY KEY REFERENCES chats(id) ON DELETE CASCADE,
    message_id UUID NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    pinned_by UUID NOT NULL REFERENCES users(id),
    pinned_at TIMESTAMPTZ NOT NULL
);
