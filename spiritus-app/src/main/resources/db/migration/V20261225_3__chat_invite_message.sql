-- #572: адресное приглашение — карточка в личке вместо общей ссылки.
-- message_id — сообщение-карточка в личке (при удалении сообщения связь обнуляется);
-- expires_at — срок приглашения (7 дней, как у ссылки из #53).
ALTER TABLE chat_invites ADD COLUMN message_id UUID REFERENCES messages(id) ON DELETE SET NULL;
ALTER TABLE chat_invites ADD COLUMN expires_at TIMESTAMPTZ;
CREATE INDEX idx_chat_invites_message ON chat_invites(message_id);
UPDATE chat_invites SET expires_at = updated_at + INTERVAL '7 days' WHERE expires_at IS NULL;
