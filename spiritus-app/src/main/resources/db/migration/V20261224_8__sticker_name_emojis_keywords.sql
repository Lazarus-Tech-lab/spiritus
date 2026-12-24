-- #457: имя, список эмодзи и ключевые слова у стикера/смайлика (JSON-массивы строк в VARCHAR)
ALTER TABLE stickers ADD COLUMN IF NOT EXISTS name VARCHAR(32);
ALTER TABLE stickers ADD COLUMN IF NOT EXISTS emojis VARCHAR(1024);
ALTER TABLE stickers ADD COLUMN IF NOT EXISTS keywords VARCHAR(1024);
UPDATE stickers
   SET emojis = '["' || REPLACE(REPLACE(emoji, '\', '\\'), '"', '\"') || '"]'
 WHERE emojis IS NULL AND emoji IS NOT NULL AND emoji <> '';
