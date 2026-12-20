-- #53 (B22): приглашения в каналы. Участник добавляется в канал только через приглашение,
-- которое приглашённый принимает или отклоняет; моментальное добавление убрано.
-- Роль в приглашении — только ADMIN или SUBSCRIBER (роль POSTER удалена).
CREATE TABLE chat_invites (
    id UUID PRIMARY KEY,
    chat_id UUID NOT NULL REFERENCES chats(id),
    user_id UUID NOT NULL REFERENCES users(id),
    invited_by UUID NOT NULL REFERENCES users(id),
    role VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    UNIQUE (chat_id, user_id)
);
CREATE INDEX idx_chat_invites_user ON chat_invites(user_id, status);
CREATE INDEX idx_chat_invites_chat ON chat_invites(chat_id);

-- #53 (B22): роль POSTER удалена — существующие постеры становятся администраторами.
UPDATE chat_participants SET role = 'ADMIN' WHERE role = 'POSTER';