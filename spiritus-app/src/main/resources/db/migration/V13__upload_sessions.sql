-- #84 (этап 3): resumable-загрузка файлов частями. Чанки складываются во временный файл на диске,
-- при завершении файл уходит в FileStorage и создаётся обычное вложение.
CREATE TABLE upload_sessions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(128) NOT NULL,
    kind VARCHAR(24),
    duration_sec INTEGER,
    waveform VARCHAR(255),
    total_size BIGINT NOT NULL,
    received_size BIGINT NOT NULL,
    temp_file VARCHAR(512) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_upload_sessions_user ON upload_sessions(user_id);
