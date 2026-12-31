-- #690: боты (расширение users с kind=BOT) и их команды. API управления — в следующих задачах эпика #689.
CREATE TABLE bots (
    user_id     UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    owner_id    UUID REFERENCES users (id) ON DELETE SET NULL,
    token_hash  TEXT,
    description VARCHAR(512),
    created_at  TIMESTAMPTZ NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_bots_owner ON bots (owner_id);

CREATE TABLE bot_commands (
    id          UUID PRIMARY KEY,
    bot_user_id UUID NOT NULL REFERENCES bots (user_id) ON DELETE CASCADE,
    scope       VARCHAR(16) NOT NULL DEFAULT 'DEFAULT' CHECK (scope IN ('DEFAULT', 'CHAT')),
    chat_id     UUID REFERENCES chats (id) ON DELETE CASCADE,
    language    VARCHAR(8),
    command     VARCHAR(32) NOT NULL,
    description VARCHAR(256) NOT NULL,
    CONSTRAINT chk_bot_commands_chat CHECK ((scope = 'CHAT') = (chat_id IS NOT NULL))
);
CREATE INDEX idx_bot_commands_bot ON bot_commands (bot_user_id);
CREATE INDEX idx_bot_commands_chat ON bot_commands (chat_id) WHERE chat_id IS NOT NULL;
