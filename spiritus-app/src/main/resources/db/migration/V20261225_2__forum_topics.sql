-- #424: темы (форум) в группах. Всё аддитивно: старые клиенты видят форум как обычную группу.
ALTER TABLE chats ADD COLUMN is_forum BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE chat_topics (
    id              UUID PRIMARY KEY,
    chat_id         UUID         NOT NULL REFERENCES chats (id) ON DELETE CASCADE,
    title           VARCHAR(128) NOT NULL,
    icon_color      INTEGER,
    icon_emoji      VARCHAR(32),
    created_by      UUID         NOT NULL REFERENCES users (id),
    created_at      TIMESTAMPTZ  NOT NULL,
    closed_at       TIMESTAMPTZ,
    is_general      BOOLEAN      NOT NULL DEFAULT FALSE,
    last_message_at TIMESTAMPTZ,
    deleted_at      TIMESTAMPTZ
);
CREATE INDEX idx_chat_topics_chat ON chat_topics (chat_id);
-- Одна «General» на чат.
CREATE UNIQUE INDEX uq_chat_topics_general ON chat_topics (chat_id) WHERE is_general;

-- Удаление темы мягкое (deleted_at): её сообщения мягко удаляются и сохраняют topic_id, не всплывая в General.
-- topic_id NULL = «General» (в т.ч. все сообщения, отправленные до включения форума).
-- FK без CASCADE: физического удаления тем сервис не делает (каскад упёрся бы во вложения/уведомления).
ALTER TABLE messages ADD COLUMN topic_id UUID REFERENCES chat_topics (id);
CREATE INDEX idx_messages_chat_topic_created ON messages (chat_id, topic_id, created_at);

CREATE TABLE chat_topic_reads (
    topic_id     UUID        NOT NULL REFERENCES chat_topics (id) ON DELETE CASCADE,
    user_id      UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    last_read_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (topic_id, user_id)
);
