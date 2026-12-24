-- #19: превью первой http(s)-ссылки сообщения (OpenGraph); картинка лежит в FileStorage.
CREATE TABLE message_link_previews (
    message_id UUID PRIMARY KEY REFERENCES messages(id) ON DELETE CASCADE,
    url TEXT NOT NULL,
    title TEXT,
    description TEXT,
    site_name VARCHAR(256),
    image_storage_key VARCHAR(512),
    created_at TIMESTAMPTZ NOT NULL
);
