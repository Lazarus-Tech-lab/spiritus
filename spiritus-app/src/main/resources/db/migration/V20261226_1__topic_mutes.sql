-- #621: mute отдельной темы форума для пользователя. Снятие mute = удаление строки.
CREATE TABLE chat_topic_mutes (
    topic_id    UUID        NOT NULL REFERENCES chat_topics (id) ON DELETE CASCADE,
    user_id     UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    muted_until TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (topic_id, user_id)
);
