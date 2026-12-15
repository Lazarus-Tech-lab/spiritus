-- v5: прочтение чата помечает его уведомления прочитанными
-- (UPDATE ... WHERE recipient_id = ? AND chat_id = ? AND is_read = FALSE).
CREATE INDEX idx_notifications_recipient_chat_unread
    ON notifications(recipient_id, chat_id, is_read, created_at);

-- Бэклог, накопленный до v5 (is_read никогда не выставлялся): всё, что уже
-- прочитано по lastReadAt участника, помечаем прочитанным.
UPDATE notifications n
SET is_read = TRUE
FROM chat_participants p
WHERE n.is_read = FALSE
  AND p.chat_id = n.chat_id
  AND p.user_id = n.recipient_id
  AND p.last_read_at IS NOT NULL
  AND n.created_at <= p.last_read_at;
