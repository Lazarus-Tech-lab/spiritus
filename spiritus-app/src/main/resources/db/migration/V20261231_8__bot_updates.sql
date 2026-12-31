-- #695: очередь обновлений бота для getUpdates (сервис spiritus-bot-api, общая БД).
-- update_id монотонен в пределах бота (bots.last_update_id); записи старше 24 ч чистит сервис.
CREATE TABLE bot_updates (
    bot_user_id UUID        NOT NULL REFERENCES bots (user_id) ON DELETE CASCADE,
    update_id   BIGINT      NOT NULL,
    type        VARCHAR(32) NOT NULL,
    payload     TEXT        NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (bot_user_id, update_id)
);
CREATE INDEX idx_bot_updates_created ON bot_updates (created_at);

ALTER TABLE bots ADD COLUMN last_update_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE bots ADD COLUMN allowed_updates TEXT;
