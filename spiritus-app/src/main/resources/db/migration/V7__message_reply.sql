-- #8: ответ на сообщение (reply). Отдельно от parent_message_id (комментарии к посту канала).
-- ON DELETE SET NULL: истёкшие SECRET-сообщения удаляются физически — ответы на них остаются без цитаты.
ALTER TABLE messages ADD COLUMN reply_to_message_id UUID NULL REFERENCES messages(id) ON DELETE SET NULL;
CREATE INDEX idx_messages_reply_to ON messages(reply_to_message_id) WHERE reply_to_message_id IS NOT NULL;
