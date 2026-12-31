-- #682: тема форума для отложенного сообщения (null — General / не форум)
ALTER TABLE scheduled_messages ADD COLUMN topic_id UUID;
