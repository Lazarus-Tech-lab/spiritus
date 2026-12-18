package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.PostCommentReadJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaPostCommentReadRepository extends JpaRepository<PostCommentReadJpaEntity, UUID> {
    Optional<PostCommentReadJpaEntity> findByUserIdAndPostId(UUID userId, UUID postId);

    List<PostCommentReadJpaEntity> findByUserIdAndPostIdIn(UUID userId, Collection<UUID> postIds);
}