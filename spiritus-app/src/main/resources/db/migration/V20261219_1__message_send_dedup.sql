-- #31 (B8): ключ идемпотентности для очереди исходящих. Клиент генерирует clientNonce при постановке
-- в очередь; повтор после таймаута/обрыва сети возвращает уже созданное сообщение вместо дубля.
-- Отдельная таблица: поле nonce в messages остаётся крипто-IV для SECRET и ключом шифрования не является.
CREATE TABLE message_send_dedup (
    id UUID PRIMARY KEY,
    sender_id UUID NOT NULL REFERENCES users(id),
    chat_id UUID NOT NULL REFERENCES chats(id) ON DELETE CASCADE,
    client_nonce TEXT NOT NULL,
    message_id UUID NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_message_send_dedup UNIQUE (sender_id, chat_id, client_nonce)
);
CREATE INDEX idx_message_send_dedup_message ON message_send_dedup(message_id);
