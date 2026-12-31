-- #690: разметка кнопок сообщения бота/системы (JSON как текст, хранится как есть).
ALTER TABLE messages ADD COLUMN reply_markup TEXT;
