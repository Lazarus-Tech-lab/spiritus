-- #25/#27: упоминания @ник в сообщениях. Одна строка на (сообщение, упомянутый пользователь);
-- разбор при отправке/правке/пересылке только сервером по открытому тексту (в SECRET тело зашифровано — упоминаний нет).
-- Удаление сообщения физически (истёкшие SECRET) уносит и упоминания; мягкое удаление учитывает счётчик (deletedAt).
CREATE TABLE message_mentions (
    id UUID PRIMARY KEY,
    message_id UUID NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_message_mentions_message_user UNIQUE (message_id, user_id)
);
CREATE INDEX idx_message_mentions_message ON message_mentions(message_id);
CREATE INDEX idx_message_mentions_user ON message_mentions(user_id);
