package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.PostCommentReadRepository;
import ru.spiritus.infrastructure.persistence.JpaPostCommentReadRepository;
import ru.spiritus.infrastructure.persistence.entity.PostCommentReadJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Адаптер отметок прочтения комментариев (#83): маркер на (user, post), read_at только вперёд. */
@Repository
public class PostCommentReadRepositoryAdapter implements PostCommentReadRepository {
    private final JpaPostCommentReadRepository jpa;

    public PostCommentReadRepositoryAdapter(JpaPostCommentReadRepository jpa) {
        this.jpa = jpa;
    }

    @Override public Map<UUID, Instant> findReadAtBatch(UUID userId, Collection<UUID> postIds) {
        if (userId == null || postIds == null || postIds.isEmpty()) return Map.of();
        Map<UUID, Instant> result = new HashMap<>();
        for (PostCommentReadJpaEntity e : jpa.findByUserIdAndPostIdIn(userId, postIds)) {
            result.put(e.getPostId(), e.getReadAt());
        }
        return result;
    }

    @Override @Transactional
    public void saveReadAt(UUID userId, UUID postId, Instant at) {
        if (userId == null || postId == null || at == null) return;
        jpa.findByUserIdAndPostId(userId, postId).ifPresentOrElse(existing -> {
            // Маркер двигается только вперёд: более старая отметка игнорируется.
            if (at.isAfter(existing.getReadAt())) {
                jpa.save(new PostCommentReadJpaEntity(existing.getId(), userId, postId, at));
            }
        }, () -> jpa.save(new PostCommentReadJpaEntity(UUID.randomUUID(), userId, postId, at)));
    }
}