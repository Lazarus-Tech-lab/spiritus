package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.NotificationJpaEntity;

import java.time.Instant;
import java.util.UUID;

public interface JpaNotificationRepository extends JpaRepository<NotificationJpaEntity, UUID> {
    void deleteByMessageId(UUID messageId);

    /** #7: очистка истории чата убирает и его уведомления (иначе висит непрочитанное). */
    void deleteByChatId(UUID chatId);

    /** Прочтение чата закрывает его уведомления (иначе SSE-снапшот непрочитанных растёт бесконечно). */
    @Modifying
    @Query(value = """
            UPDATE notifications SET is_read = TRUE
            WHERE recipient_id = :recipientId AND chat_id = :chatId
              AND is_read = FALSE AND created_at <= :upTo
            """, nativeQuery = true)
    int markReadUpTo(@Param("recipientId") UUID recipientId, @Param("chatId") UUID chatId, @Param("upTo") Instant upTo);
}
