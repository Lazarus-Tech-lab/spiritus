-- #319: свои смайлики — пак вида EMOJI (смайлики в тексте размером с эмодзи); прежние паки — STICKER.
ALTER TABLE sticker_packs ADD COLUMN kind VARCHAR(16) NOT NULL DEFAULT 'STICKER';
