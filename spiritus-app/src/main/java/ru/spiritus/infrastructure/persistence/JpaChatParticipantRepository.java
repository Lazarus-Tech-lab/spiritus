package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.ChatParticipantJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaChatParticipantRepository extends JpaRepository<ChatParticipantJpaEntity, UUID> {
    List<ChatParticipantJpaEntity> findByChatId(UUID chatId);
    List<ChatParticipantJpaEntity> findByChatIdIn(Collection<UUID> chatIds);
    Optional<ChatParticipantJpaEntity> findByChatIdAndUserId(UUID chatId, UUID userId);
    List<ChatParticipantJpaEntity> findByUserId(UUID userId);
    void deleteByChatIdAndUserId(UUID chatId, UUID userId);
    long countByUserIdAndChatFolderId(UUID userId, UUID chatFolderId);
    /** #254: сколько чатов пользователь закрепил. */
    long countByUserIdAndPinnedAtIsNotNull(UUID userId);

    /** #7: закреплённые чаты пользователя, свежие закрепления первыми. */
    List<ChatParticipantJpaEntity> findByUserIdAndPinnedAtIsNotNullOrderByPinnedAtDesc(UUID userId);

    @Modifying
    @Query("update ChatParticipantJpaEntity p set p.chatFolderId = null where p.chatFolderId = :folderId")
    int clearFolderAssignments(@Param("folderId") UUID folderId);
}
