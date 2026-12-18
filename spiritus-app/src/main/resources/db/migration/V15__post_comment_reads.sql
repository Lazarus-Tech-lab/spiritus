-- #83: отметки прочтения комментариев к постам канала. Одна строка на (пост, пользователь);
-- read_at — момент последнего открытия треда комментариев; счётчик непрочитанных в ленте считается батч-запросами.
-- Физическое удаление поста (#72, cleanup SECRET) уносит отметки (cascade).
CREATE TABLE post_comment_reads (
    id UUID PRIMARY KEY,
    post_id UUID NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id),
    read_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_post_comment_reads_post_user UNIQUE (post_id, user_id)
);
CREATE INDEX idx_post_comment_reads_user ON post_comment_reads(user_id);
CREATE INDEX idx_post_comment_reads_post ON post_comment_reads(post_id);