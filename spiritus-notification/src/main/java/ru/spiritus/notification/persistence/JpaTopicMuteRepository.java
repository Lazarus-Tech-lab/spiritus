package ru.spiritus.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.notification.persistence.entity.TopicMuteJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface JpaTopicMuteRepository extends JpaRepository<TopicMuteJpaEntity, TopicMuteJpaEntity.Key> {
    /**
     * Только для чатов с is_forum = true (после выключения форума темы и mute остаются в БД, но не действуют).
     * Один запрос на сообщение:тема = topic_id сообщения, а для сообщения без темы - General чата (в не-форуме её нет).
     * Строки: [user_id, muted_until] действующих mute.
     */
    @Query("select m.userId, m.mutedUntil from TopicMuteJpaEntity m where m.mutedUntil > :now "
            + "and exists (select 1 from ChatForumRefJpaEntity c where c.id = :chatId and c.forum = true) and m.topicId = "
            + "coalesce((select x.topicId from MessageTopicJpaEntity x where x.id = :messageId), "
            + "(select t.id from ChatTopicRefJpaEntity t where t.chatId = :chatId and t.general = true))")
    List<Object[]> activeMutes(@Param("messageId") UUID messageId, @Param("chatId") UUID chatId, @Param("now") Instant now);
}
