-- #84 (этап 1): несколько разрешений изображения.
-- processed_* = preview (~1280 px, как раньше оптимизированный вариант), thumb_* = миниатюра (~320 px),
-- оригинал остаётся в storage_key. Отдача: GET /api/attachments/{id}/content?variant=thumb|preview|original
-- (без variant — preview, если готов, иначе оригинал; thumb при отсутствии отдаёт preview/оригинал).
ALTER TABLE attachments
    ADD COLUMN thumb_storage_key TEXT,
    ADD COLUMN thumb_content_type VARCHAR(128),
    ADD COLUMN thumb_size_bytes BIGINT;
