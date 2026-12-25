-- #160: цитата фрагмента чужого сообщения (над пузырём ответа)
ALTER TABLE messages ADD COLUMN quote_text TEXT NULL;
ALTER TABLE messages ADD COLUMN quote_offset INT NULL;
