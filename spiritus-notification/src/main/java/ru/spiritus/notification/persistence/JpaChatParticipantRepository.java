package ru.spiritus.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.notification.persistence.entity.ChatParticipantJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaChatParticipantRepository extends JpaRepository<ChatParticipantJpaEntity, UUID> {
    List<ChatParticipantJpaEntity> findByChatId(UUID chatId);

    /** #313: только id участников — без загрузки entity (канал на 5000 — 5000 строк на каждое событие). */
    @Query("select p.userId from ChatParticipantJpaEntity p where p.chatId = :chatId")
    List<UUID> findUserIdsByChatId(@Param("chatId") UUID chatId);

    /** Собеседники пользователя по всем его чатам, включая его самого (#48). */
    @Query("select distinct p2.userId from ChatParticipantJpaEntity p1, ChatParticipantJpaEntity p2 "
            + "where p1.userId = :userId and p2.chatId = p1.chatId")
    List<UUID> findCoParticipantUserIds(@Param("userId") UUID userId);
}
