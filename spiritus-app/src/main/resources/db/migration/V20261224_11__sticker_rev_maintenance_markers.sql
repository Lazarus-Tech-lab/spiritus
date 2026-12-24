-- #511: ревизия файла стикера (сброс клиентского кэша после починки анимированного WebP) + маркеры разовых задач
ALTER TABLE stickers ADD COLUMN IF NOT EXISTS rev INT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS maintenance_markers (
    marker_key VARCHAR(64) PRIMARY KEY,
    done_at    TIMESTAMP NOT NULL
);
