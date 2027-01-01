-- Тестовая схема (в проде её ведёт Flyway spiritus-app). Только колонки, которые читает bot-api.
CREATE TABLE IF NOT EXISTS users (
    id UUID PRIMARY KEY,
    tg_num BIGINT NOT NULL UNIQUE,
    username VARCHAR(64) NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    kind VARCHAR(16) NOT NULL DEFAULT 'USER'
);
CREATE TABLE IF NOT EXISTS chats (
    id UUID PRIMARY KEY,
    tg_num BIGINT NOT NULL UNIQUE,
    type VARCHAR(16) NOT NULL,
    title VARCHAR(255),
    is_forum BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE IF NOT EXISTS chat_topics (
    id UUID PRIMARY KEY,
    chat_id UUID NOT NULL,
    thread_num BIGINT NOT NULL,
    is_general BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_at TIMESTAMP WITH TIME ZONE
);
CREATE TABLE IF NOT EXISTS chat_participants (
    chat_id UUID NOT NULL,
    user_id UUID NOT NULL,
    PRIMARY KEY (chat_id, user_id)
);
CREATE TABLE IF NOT EXISTS messages (
    id UUID PRIMARY KEY,
    chat_id UUID NOT NULL,
    chat_seq BIGINT,
    topic_id UUID
);
CREATE TABLE IF NOT EXISTS bots (
    user_id UUID PRIMARY KEY,
    token_hash TEXT,
    can_join_groups BOOLEAN NOT NULL DEFAULT TRUE,
    privacy_mode BOOLEAN NOT NULL DEFAULT TRUE,
    inline_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    revoked_at TIMESTAMP,
    last_update_id BIGINT NOT NULL DEFAULT 0,
    allowed_updates TEXT,
    webhook_url TEXT,
    webhook_secret VARCHAR(256),
    webhook_certificate TEXT,
    webhook_max_connections INT NOT NULL DEFAULT 40,
    webhook_allowed_updates TEXT,
    webhook_last_error_at TIMESTAMP WITH TIME ZONE,
    webhook_last_error_message TEXT,
    webhook_locked_until TIMESTAMP WITH TIME ZONE
);
CREATE TABLE IF NOT EXISTS bot_updates (
    bot_user_id UUID NOT NULL,
    update_id BIGINT NOT NULL,
    type VARCHAR(32) NOT NULL,
    payload TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    PRIMARY KEY (bot_user_id, update_id)
);
