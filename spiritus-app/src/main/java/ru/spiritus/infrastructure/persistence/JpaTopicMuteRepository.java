package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.TopicMuteJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #621: mute тем. */
public interface JpaTopicMuteRepository extends JpaRepository<TopicMuteJpaEntity, TopicMuteJpaEntity.Key> {
    List<TopicMuteJpaEntity> findByUserIdAndTopicIdIn(UUID userId, Collection<UUID> topicIds);

    @Modifying
    @Query("delete from TopicMuteJpaEntity m where m.topicId = :topicId")
    int deleteByTopicId(@Param("topicId") UUID topicId);
}
