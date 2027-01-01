-- #697: заметки «Что нового» от @spiritus: отписка и учёт доставленных версий
ALTER TABLE users ADD COLUMN release_notes_optout BOOLEAN NOT NULL DEFAULT false;

CREATE TABLE release_note_deliveries (
    user_id      UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    platform     VARCHAR(16) NOT NULL,
    version      VARCHAR(32) NOT NULL,
    delivered_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (user_id, platform, version)
);
