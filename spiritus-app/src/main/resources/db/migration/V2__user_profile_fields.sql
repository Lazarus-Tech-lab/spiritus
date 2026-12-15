ALTER TABLE users ADD COLUMN avatar_storage_key TEXT;
ALTER TABLE users ADD COLUMN status_text VARCHAR(255);
ALTER TABLE users ADD COLUMN last_seen_at TIMESTAMPTZ;
