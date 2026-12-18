package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** Порт: отметки прочтения комментариев к постам (#83) — одна строка (user, post) -> read_at. */
public interface PostCommentReadRepository {
    /** Батч: пост -> read_at; посты без отметки в карту не попадают. Пустая коллекция -> пустая карта. */
    Map<UUID, Instant> findReadAtBatch(UUID userId, Collection<UUID> postIds);

    /** Upsert идемпотентен: read_at двигается только вперёд. */
    void saveReadAt(UUID userId, UUID postId, Instant at);
}