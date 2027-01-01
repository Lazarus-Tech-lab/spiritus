-- #748: баны участников групп/каналов (Bot API banChatMember). until_date NULL — навсегда.
CREATE TABLE chat_bans (
    chat_id    UUID         NOT NULL REFERENCES chats (id) ON DELETE CASCADE,
    user_id    UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    banned_by  UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    until_date TIMESTAMPTZ,
    created_at TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (chat_id, user_id)
);
