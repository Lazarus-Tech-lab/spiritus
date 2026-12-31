-- #694: @botfather — системный бот управления ботами (kind=SYSTEM), настройки ботов, диалоги.
ALTER TABLE bots ADD COLUMN token_prefix VARCHAR(32);
ALTER TABLE bots ADD COLUMN about VARCHAR(120);
ALTER TABLE bots ADD COLUMN privacy_mode BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE bots ADD COLUMN can_join_groups BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE bots ADD COLUMN revoked_at TIMESTAMPTZ;
CREATE UNIQUE INDEX uq_bots_token_hash ON bots (token_hash) WHERE token_hash IS NOT NULL;

ALTER TABLE system_settings ADD COLUMN bots_creation_enabled BOOLEAN NOT NULL DEFAULT TRUE;

-- password_hash='!' не совпадает ни с одним хешем: войти нельзя. Если username занят человеком, вставка
-- пропускается, а BotFatherInitializer пишет об этом в лог.
INSERT INTO users (id, username, display_name, password_hash, role, kind, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000002', 'botfather', 'BotFather', '!', 'USER', 'SYSTEM', now(), now())
ON CONFLICT DO NOTHING;

INSERT INTO bots (user_id, owner_id, description, created_at, updated_at)
SELECT id, NULL, 'Создание и настройка ботов', now(), now() FROM users
WHERE id = '00000000-0000-0000-0000-000000000002'
ON CONFLICT DO NOTHING;

INSERT INTO bot_commands (id, bot_user_id, scope, language, command, description)
SELECT gen_random_uuid(), b.user_id, 'DEFAULT', NULL, c.command, c.description
FROM bots b, (VALUES
    ('newbot', 'Создать нового бота'), ('mybots', 'Мои боты'), ('token', 'Показать начало токена'),
    ('revoke', 'Перевыпустить токен'), ('setdescription', 'Описание бота'), ('setabouttext', 'Короткое «О боте»'),
    ('setcommands', 'Команды бота'), ('setuserpic', 'Аватар бота'), ('setprivacy', 'Режим приватности'),
    ('setjoingroups', 'Разрешить добавление в группы'), ('deletebot', 'Удалить бота'),
    ('cancel', 'Отменить текущее действие'), ('help', 'Справка')) AS c(command, description)
WHERE b.user_id = '00000000-0000-0000-0000-000000000002'
  AND NOT EXISTS (SELECT 1 FROM bot_commands x WHERE x.bot_user_id = b.user_id);

CREATE TABLE botfather_dialogs (
    user_id     UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    state       VARCHAR(32) NOT NULL,
    bot_user_id UUID,
    data        VARCHAR(256),
    updated_at  TIMESTAMPTZ NOT NULL
);
