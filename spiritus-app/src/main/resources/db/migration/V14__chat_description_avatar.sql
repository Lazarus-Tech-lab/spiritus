-- #82: описание и аватарка групповых чатов и каналов (в DIRECT/SECRET/SELF не используются).
ALTER TABLE chats
    ADD COLUMN description VARCHAR(255),
    ADD COLUMN avatar_storage_key VARCHAR(500);
