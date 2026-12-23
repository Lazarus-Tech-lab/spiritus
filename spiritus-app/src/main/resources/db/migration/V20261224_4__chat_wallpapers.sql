-- #405: фон канала/группы от администратора — виден всем участникам; участник может его отключить у себя.
CREATE TABLE chat_wallpapers (
    chat_id UUID PRIMARY KEY REFERENCES chats(id) ON DELETE CASCADE,
    spec TEXT NOT NULL,
    attachment_id UUID REFERENCES attachments(id) ON DELETE SET NULL,
    updated_by UUID REFERENCES users(id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_chat_wallpapers_attachment ON chat_wallpapers(attachment_id);

CREATE TABLE chat_wallpaper_opt_outs (
    chat_id UUID NOT NULL REFERENCES chats(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (chat_id, user_id)
);
