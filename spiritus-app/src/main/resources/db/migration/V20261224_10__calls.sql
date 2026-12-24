-- #465: звонки 1:1 (WebRTC-сигналинг идёт через REST + RabbitMQ + SSE, здесь только серверное состояние и история).
CREATE TABLE calls (
    id                 UUID        PRIMARY KEY,
    chat_id            UUID        NOT NULL REFERENCES chats (id) ON DELETE CASCADE,
    caller_id          UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    callee_id          UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    caller_session_id  UUID        NOT NULL,
    callee_session_id  UUID,
    status             VARCHAR(16) NOT NULL,
    end_reason         VARCHAR(16),
    video              BOOLEAN     NOT NULL DEFAULT FALSE,
    video_used         BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    answered_at        TIMESTAMPTZ,
    ended_at           TIMESTAMPTZ,
    message_id         UUID        REFERENCES messages (id) ON DELETE SET NULL
);
CREATE INDEX idx_calls_caller ON calls (caller_id, created_at DESC);
CREATE INDEX idx_calls_callee ON calls (callee_id, created_at DESC);
CREATE INDEX idx_calls_status ON calls (status);
CREATE INDEX idx_calls_message ON calls (message_id);

-- Кто может мне звонить: EVERYONE | CONTACTS | NOBODY; NULL = CONTACTS.
ALTER TABLE users ADD COLUMN calls_privacy VARCHAR(16);
