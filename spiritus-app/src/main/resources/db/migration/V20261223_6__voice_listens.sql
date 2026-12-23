-- #351: кто прослушал голосовое / кружок — синхронно на всех устройствах; отправитель видит, что его прослушали.
CREATE TABLE voice_listens (
    attachment_id UUID NOT NULL REFERENCES attachments(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    listened_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (attachment_id, user_id)
);
