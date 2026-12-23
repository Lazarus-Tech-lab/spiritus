-- #331: история фото профиля (и публичное фото #332). id фото = UUID из ключа файла avatars/{uuid}.{ext}:
-- ссылка /api/public/avatars/{userId}/photos/{id} строится без запроса и не угадывается.
CREATE TABLE user_photos (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind VARCHAR(16) NOT NULL,
    storage_key VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_user_photos_user_kind ON user_photos (user_id, kind, created_at DESC);

-- Текущие аватарки — первые записи истории.
INSERT INTO user_photos (id, user_id, kind, storage_key, created_at)
SELECT COALESCE(CAST(substring(avatar_storage_key FROM 'avatars/([0-9a-fA-F-]{36})') AS UUID), gen_random_uuid()),
       id, 'MAIN', avatar_storage_key, COALESCE(updated_at, now())
FROM users WHERE avatar_storage_key IS NOT NULL AND avatar_storage_key <> '';
