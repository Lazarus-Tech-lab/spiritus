-- #713: webhook-доставка обновлений бота (сервис spiritus-bot-api, общая БД). app эти колонки не читает.
ALTER TABLE bots ADD COLUMN webhook_url TEXT;
ALTER TABLE bots ADD COLUMN webhook_secret VARCHAR(256);
ALTER TABLE bots ADD COLUMN webhook_certificate TEXT;
ALTER TABLE bots ADD COLUMN webhook_max_connections INT NOT NULL DEFAULT 40;
ALTER TABLE bots ADD COLUMN webhook_allowed_updates TEXT;
ALTER TABLE bots ADD COLUMN webhook_last_error_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE bots ADD COLUMN webhook_last_error_message TEXT;
ALTER TABLE bots ADD COLUMN webhook_locked_until TIMESTAMP WITH TIME ZONE;
