-- #371: расшифровка голосовых (одна на вложение, общая для всех участников). status: PENDING | DONE | FAILED.
CREATE TABLE voice_transcriptions (
    attachment_id UUID PRIMARY KEY REFERENCES attachments(id) ON DELETE CASCADE,
    status VARCHAR(16) NOT NULL,
    text TEXT,
    updated_at TIMESTAMPTZ NOT NULL
);
