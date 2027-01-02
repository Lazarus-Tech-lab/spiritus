-- #752: ограничения участников групп/каналов (Bot API restrictChatMember). until_date NULL — навсегда.
CREATE TABLE chat_restrictions (
    chat_id           UUID        NOT NULL REFERENCES chats (id) ON DELETE CASCADE,
    user_id           UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    can_send_messages BOOLEAN     NOT NULL,
    can_send_media    BOOLEAN     NOT NULL,
    can_send_polls    BOOLEAN     NOT NULL,
    can_send_other    BOOLEAN     NOT NULL,
    restricted_by     UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    until_date        TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (chat_id, user_id)
);
