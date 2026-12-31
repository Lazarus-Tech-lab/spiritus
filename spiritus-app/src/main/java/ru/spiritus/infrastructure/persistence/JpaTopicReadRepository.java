package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.TopicReadJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #424: границы прочтения тем. */
public interface JpaTopicReadRepository extends JpaRepository<TopicReadJpaEntity, TopicReadJpaEntity.Key> {
    List<TopicReadJpaEntity> findByUserIdAndTopicIdIn(UUID userId, Collection<UUID> topicIds);

    @Modifying
    @Query("delete from TopicReadJpaEntity r where r.topicId = :topicId")
    int deleteByTopicId(@Param("topicId") UUID topicId);
}
