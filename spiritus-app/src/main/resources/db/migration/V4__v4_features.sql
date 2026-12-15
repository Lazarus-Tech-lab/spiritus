-- SECRET-сообщения: шифротекст уже в body, добавляем nonce и срок жизни на сервере (24 часа)
ALTER TABLE messages ADD COLUMN nonce TEXT;
ALTER TABLE messages ADD COLUMN expires_at TIMESTAMPTZ;
CREATE INDEX idx_messages_expires_at ON messages(expires_at);

-- Стикерпаки
CREATE TABLE sticker_packs (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES users(id),
    title VARCHAR(64) NOT NULL,
    description VARCHAR(512),
    preview_sticker_id UUID,
    is_public BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ
);

CREATE TABLE stickers (
    id UUID PRIMARY KEY,
    pack_id UUID NOT NULL REFERENCES sticker_packs(id),
    storage_key TEXT NOT NULL,
    content_type VARCHAR(128) NOT NULL,
    size_bytes BIGINT NOT NULL,
    width INTEGER NOT NULL,
    height INTEGER NOT NULL,
    emoji VARCHAR(32),
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ
);

ALTER TABLE sticker_packs
    ADD CONSTRAINT fk_sticker_packs_preview FOREIGN KEY (preview_sticker_id)
    REFERENCES stickers(id) DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE user_sticker_packs (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    pack_id UUID NOT NULL REFERENCES sticker_packs(id),
    sort_order INTEGER NOT NULL,
    added_at TIMESTAMPTZ NOT NULL,
    UNIQUE (user_id, pack_id)
);
CREATE INDEX idx_user_sticker_packs_user ON user_sticker_packs(user_id);

-- Вложения: стикер-снапшоты и медиа-обработка
ALTER TABLE attachments ADD COLUMN sticker_id UUID REFERENCES stickers(id);
ALTER TABLE attachments ADD COLUMN sticker_pack_id UUID REFERENCES sticker_packs(id);
ALTER TABLE attachments ADD COLUMN processing_status VARCHAR(16) NOT NULL DEFAULT 'QUEUED';
ALTER TABLE attachments ADD COLUMN processed_storage_key TEXT;
ALTER TABLE attachments ADD COLUMN processed_content_type VARCHAR(128);
ALTER TABLE attachments ADD COLUMN processed_size_bytes BIGINT;
-- Уже загруженное до медиа-воркера не обрабатываем: остаётся в оригиналах.
UPDATE attachments SET processing_status = 'SKIPPED';
