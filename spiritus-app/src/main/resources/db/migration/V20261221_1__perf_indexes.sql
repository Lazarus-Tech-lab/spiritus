-- #204: индексы для частых запросов без индекса.
-- Комментарии к постам каналов и их счётчики: where parent_message_id = ? / in (...).
CREATE INDEX IF NOT EXISTS idx_messages_parent ON messages(parent_message_id) WHERE parent_message_id IS NOT NULL;
-- Содержимое стикерпака: where pack_id = ? and deleted_at is null order by sort_order.
CREATE INDEX IF NOT EXISTS idx_stickers_pack ON stickers(pack_id);
