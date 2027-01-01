-- #750: номер темы внутри чата (message_thread_id Bot API). General = 1, остальные темы — по created_at с 2.
ALTER TABLE chat_topics ADD COLUMN thread_num BIGINT;

UPDATE chat_topics SET thread_num = 1 WHERE is_general;

UPDATE chat_topics t
SET thread_num = n.num
FROM (
    SELECT id, 1 + ROW_NUMBER() OVER (PARTITION BY chat_id ORDER BY created_at, id) AS num
    FROM chat_topics
    WHERE NOT is_general
) n
WHERE t.id = n.id;

ALTER TABLE chat_topics ALTER COLUMN thread_num SET NOT NULL;
ALTER TABLE chat_topics ADD CONSTRAINT uq_chat_topics_thread_num UNIQUE (chat_id, thread_num);
