-- #327: опросы (POLL: один или несколько ответов, анонимные или открытые) и списки задач (CHECKLIST).
-- Опрос привязан к сообщению (текст сообщения = вопрос — превью и поиск работают как раньше).
CREATE TABLE polls (
    id UUID PRIMARY KEY,
    message_id UUID NOT NULL UNIQUE REFERENCES messages(id) ON DELETE CASCADE,
    kind VARCHAR(16) NOT NULL,
    question VARCHAR(300) NOT NULL,
    multiple BOOLEAN NOT NULL,
    anonymous BOOLEAN NOT NULL,
    closed BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE poll_options (
    id UUID PRIMARY KEY,
    poll_id UUID NOT NULL REFERENCES polls(id) ON DELETE CASCADE,
    position INT NOT NULL,
    text VARCHAR(100) NOT NULL,
    done_by UUID REFERENCES users(id) ON DELETE SET NULL,
    done_at TIMESTAMPTZ
);
CREATE INDEX ix_poll_options_poll ON poll_options (poll_id, position);
CREATE TABLE poll_votes (
    id UUID PRIMARY KEY,
    poll_id UUID NOT NULL REFERENCES polls(id) ON DELETE CASCADE,
    option_id UUID NOT NULL REFERENCES poll_options(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ux_poll_votes UNIQUE (option_id, user_id)
);
CREATE INDEX ix_poll_votes_poll ON poll_votes (poll_id, user_id);
