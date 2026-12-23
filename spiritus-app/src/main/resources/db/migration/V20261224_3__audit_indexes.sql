-- #313 (P1 #9, #10): индексы под реальные запросы, найденные аудитом.
-- Поиск по @нику (упоминания при отправке, поиск пользователей): where lower(username) like 'abc%'.
CREATE INDEX IF NOT EXISTS idx_users_username_lower ON users (lower(username) text_pattern_ops);
-- Список чатов: order by updated_at desc, id.
CREATE INDEX IF NOT EXISTS idx_chats_updated ON chats (updated_at DESC, id);
-- «Мои паки» и каталог публичных паков.
CREATE INDEX IF NOT EXISTS idx_sticker_packs_owner ON sticker_packs (owner_id);
CREATE INDEX IF NOT EXISTS idx_sticker_packs_public ON sticker_packs (is_public, updated_at DESC);
-- Уведомления: очистка по возрасту и по чату.
CREATE INDEX IF NOT EXISTS idx_notifications_created ON notifications (created_at);
CREATE INDEX IF NOT EXISTS idx_notifications_chat ON notifications (chat_id);
