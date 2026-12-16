-- #11: UnifiedPush — endpoint'ы дистрибьюторов пользователя (максимум 10 на пользователя).
CREATE TABLE push_registrations (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    endpoint TEXT NOT NULL,
    distributor VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (user_id, endpoint)
);

CREATE INDEX idx_push_registrations_user ON push_registrations(user_id);