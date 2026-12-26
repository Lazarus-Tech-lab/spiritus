-- #586: сообщение-контакт (поделиться профилем): чей профиль отправлен.
ALTER TABLE messages ADD COLUMN contact_user_id UUID NULL REFERENCES users(id) ON DELETE SET NULL;
