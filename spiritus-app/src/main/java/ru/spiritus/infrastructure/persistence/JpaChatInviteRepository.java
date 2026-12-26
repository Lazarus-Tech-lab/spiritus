package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.domain.InviteStatus;
import ru.spiritus.infrastructure.persistence.entity.ChatInviteJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #53: приглашения в каналы. */
public interface JpaChatInviteRepository extends JpaRepository<ChatInviteJpaEntity, UUID> {
    Optional<ChatInviteJpaEntity> findByChatIdAndUserId(UUID chatId, UUID userId);
    List<ChatInviteJpaEntity> findByUserIdAndStatus(UUID userId, InviteStatus status);
    List<ChatInviteJpaEntity> findByChatId(UUID chatId);
    /** #572: карточки-приглашения страницы ленты — одним запросом. */
    List<ChatInviteJpaEntity> findByMessageIdIn(java.util.Collection<UUID> messageIds);

    /** #53: при удалении чата удаляем и его приглашения. */
    @Modifying
    @Query("delete from ChatInviteJpaEntity i where i.chatId = :chatId")
    int deleteByChatId(@Param("chatId") UUID chatId);
}