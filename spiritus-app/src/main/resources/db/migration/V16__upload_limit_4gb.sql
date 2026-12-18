-- #77/#82/#83 follow-up: лимит загрузки файла увеличен до 4 ГБ (4096 МБ).
-- Обновляет единственную строку system_settings (ключ 'platform'); если строки нет — вставляет.
INSERT INTO system_settings (id, key, max_upload_size_mb, updated_by, updated_at)
VALUES (md5(random()::text || clock_timestamp()::text)::uuid, 'platform', 4096, NULL, now())
ON CONFLICT (key) DO UPDATE
    SET max_upload_size_mb = 4096,
        updated_at = now();
