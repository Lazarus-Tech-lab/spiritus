package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.MessageReactionJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaMessageReactionRepository extends JpaRepository<MessageReactionJpaEntity, UUID> {
    Optional<MessageReactionJpaEntity> findByMessageIdAndUserId(UUID messageId, UUID userId);

    List<MessageReactionJpaEntity> findByMessageIdOrderByCreatedAtAsc(UUID messageId);

    List<MessageReactionJpaEntity> findByMessageIdInOrderByCreatedAtAsc(Collection<UUID> messageIds);

    @Modifying
    @Query("delete from MessageReactionJpaEntity r where r.messageId = :messageId and r.userId = :userId")
    int deleteByMessageIdAndUserId(@Param("messageId") UUID messageId, @Param("userId") UUID userId);
}
