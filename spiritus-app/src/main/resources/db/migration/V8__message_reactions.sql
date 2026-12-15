-- #9: реакции на сообщения. Одна реакция на пользователя на сообщение (как в Telegram без Premium):
-- новая заменяет прежнюю. Удаление сообщения физически (истёкшие SECRET) уносит и реакции.
CREATE TABLE message_reactions (
    id UUID PRIMARY KEY,
    message_id UUID NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id),
    emoji VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_message_reactions_message_user UNIQUE (message_id, user_id)
);
CREATE INDEX idx_message_reactions_message ON message_reactions(message_id);
