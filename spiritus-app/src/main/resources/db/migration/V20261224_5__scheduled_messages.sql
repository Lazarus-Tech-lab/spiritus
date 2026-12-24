-- #26 (B13): отложенные сообщения. Планировщик раз в 30 с отправляет созданные записи от имени автора.
CREATE TABLE scheduled_messages (
    id UUID PRIMARY KEY,
    chat_id UUID NOT NULL REFERENCES chats(id) ON DELETE CASCADE,
    author_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    body TEXT NOT NULL,
    reply_to_message_id UUID,
    send_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(16) NOT NULL,
    message_id UUID,
    error VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_scheduled_messages_due ON scheduled_messages (status, send_at);
CREATE INDEX idx_scheduled_messages_author ON scheduled_messages (author_id, chat_id, status);
