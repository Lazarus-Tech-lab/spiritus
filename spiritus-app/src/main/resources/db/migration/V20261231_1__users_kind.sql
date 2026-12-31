-- #690: тип учётной записи: USER (человек), BOT, SYSTEM.
ALTER TABLE users ADD COLUMN kind VARCHAR(16) NOT NULL DEFAULT 'USER';
ALTER TABLE users ADD CONSTRAINT chk_users_kind CHECK (kind IN ('USER', 'BOT', 'SYSTEM'));
CREATE INDEX idx_users_kind ON users (kind) WHERE kind <> 'USER';
