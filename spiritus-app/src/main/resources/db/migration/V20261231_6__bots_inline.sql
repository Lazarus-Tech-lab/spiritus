-- #700: inline-режим ботов (@bot запрос). bots.inline_* — настройки бота; messages.via_bot_id — сообщение отправлено
-- человеком через inline-результат бота («via @bot»); нажатия callback-кнопок такого сообщения уходят этому боту.
ALTER TABLE bots ADD COLUMN inline_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE bots ADD COLUMN inline_placeholder VARCHAR(64);

ALTER TABLE messages ADD COLUMN via_bot_id UUID REFERENCES users (id) ON DELETE SET NULL;
