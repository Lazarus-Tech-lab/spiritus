-- #318: фоны чатов пользователя. chat_id IS NULL — общий фон для всех чатов; spec — JSON-описание
-- (тип color/gradient/image, цвета, угол, attachmentId, размытие, затемнение). Личная настройка: собеседник её не видит.
CREATE TABLE chat_backgrounds (
    id          UUID PRIMARY KEY,
    user_id     UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    chat_id     UUID        NULL REFERENCES chats (id) ON DELETE CASCADE,
    spec        TEXT        NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL
);

-- Один фон на (пользователь, чат) и один общий на пользователя (NULL в Postgres уникальность не нарушает — отдельный индекс).
CREATE UNIQUE INDEX ux_chat_backgrounds_user_chat ON chat_backgrounds (user_id, chat_id) WHERE chat_id IS NOT NULL;
CREATE UNIQUE INDEX ux_chat_backgrounds_user_default ON chat_backgrounds (user_id) WHERE chat_id IS NULL;
