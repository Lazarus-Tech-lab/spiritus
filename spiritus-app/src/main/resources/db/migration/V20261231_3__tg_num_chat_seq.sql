-- #690: числовые id (users.tg_num, chats.tg_num) и сквозной номер сообщения в чате (messages.chat_seq).

-- Числовые id пользователей и чатов: последовательности + бэкфилл по времени создания.
CREATE SEQUENCE users_tg_num_seq START WITH 1;
ALTER TABLE users ADD COLUMN tg_num BIGINT;
UPDATE users u SET tg_num = s.rn
FROM (SELECT id, ROW_NUMBER() OVER (ORDER BY created_at, id) AS rn FROM users) s
WHERE u.id = s.id;
SELECT setval('users_tg_num_seq', COALESCE((SELECT MAX(tg_num) FROM users), 0) + 1, false);
ALTER TABLE users ALTER COLUMN tg_num SET DEFAULT nextval('users_tg_num_seq');
ALTER TABLE users ALTER COLUMN tg_num SET NOT NULL;
ALTER TABLE users ADD CONSTRAINT uq_users_tg_num UNIQUE (tg_num);

CREATE SEQUENCE chats_tg_num_seq START WITH 1;
ALTER TABLE chats ADD COLUMN tg_num BIGINT;
UPDATE chats c SET tg_num = s.rn
FROM (SELECT id, ROW_NUMBER() OVER (ORDER BY created_at, id) AS rn FROM chats) s
WHERE c.id = s.id;
SELECT setval('chats_tg_num_seq', COALESCE((SELECT MAX(tg_num) FROM chats), 0) + 1, false);
ALTER TABLE chats ALTER COLUMN tg_num SET DEFAULT nextval('chats_tg_num_seq');
ALTER TABLE chats ALTER COLUMN tg_num SET NOT NULL;
ALTER TABLE chats ADD CONSTRAINT uq_chats_tg_num UNIQUE (tg_num);

-- Сквозной номер сообщения в чате: счётчик в chats.message_seq, номер — в messages.chat_seq.
ALTER TABLE chats ADD COLUMN message_seq BIGINT NOT NULL DEFAULT 0;
ALTER TABLE messages ADD COLUMN chat_seq BIGINT;
UPDATE messages m SET chat_seq = s.rn
FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY chat_id ORDER BY created_at, id) AS rn FROM messages) s
WHERE m.id = s.id;
UPDATE chats c SET message_seq = s.mx
FROM (SELECT chat_id, MAX(chat_seq) AS mx FROM messages GROUP BY chat_id) s
WHERE c.id = s.chat_id;
ALTER TABLE messages ALTER COLUMN chat_seq SET NOT NULL;
CREATE UNIQUE INDEX uq_messages_chat_seq ON messages (chat_id, chat_seq);
