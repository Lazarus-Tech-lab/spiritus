package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.ChatJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface JpaChatRepository extends JpaRepository<ChatJpaEntity, UUID> {

    /** #253: каналы, которыми управляет пользователь (OWNER/ADMIN). */
    @Query("""
            select c from ChatJpaEntity c, ChatParticipantJpaEntity p
            where p.chatId = c.id and p.userId = :userId
              and c.type = ru.spiritus.domain.ChatType.CHANNEL
              and p.role in (ru.spiritus.domain.ParticipantRole.OWNER, ru.spiritus.domain.ParticipantRole.ADMIN)
            order by c.updatedAt desc, c.id desc
            """)
    List<ChatJpaEntity> findAdministeredChannels(@Param("userId") UUID userId);

    // Два запроса вместо «:cursorUpdatedAt is null or ...»: PostgreSQL не может
    // определить тип параметра, который сравнивается только с null
    // (SQLState 42P18 -> 500 на GET /api/chats). Курсорные параметры здесь non-null.
    // Пустые DIRECT-чаты скрыты из списка (#57): личный чат появляется только после первого сообщения
    @Query("""
            select c from ChatJpaEntity c
            where c.id in (select p.chatId from ChatParticipantJpaEntity p where p.userId = :userId)
              and (c.type <> ru.spiritus.domain.ChatType.DIRECT
                   or exists (select 1 from MessageJpaEntity m where m.chatId = c.id))
            order by c.updatedAt desc, c.id desc
            """)
    List<ChatJpaEntity> findChatsByUserId(
            @Param("userId") UUID userId,
            org.springframework.data.domain.Pageable pageable);

    @Query("""
            select c from ChatJpaEntity c
            where c.id in (select p.chatId from ChatParticipantJpaEntity p where p.userId = :userId)
              and (c.type <> ru.spiritus.domain.ChatType.DIRECT
                   or exists (select 1 from MessageJpaEntity m where m.chatId = c.id))
              and (c.updatedAt < :cursorUpdatedAt
                   or (c.updatedAt = :cursorUpdatedAt and c.id < :cursorId))
            order by c.updatedAt desc, c.id desc
            """)
    List<ChatJpaEntity> findChatsByUserIdAfterCursor(
            @Param("userId") UUID userId,
            @Param("cursorUpdatedAt") Instant cursorUpdatedAt,
            @Param("cursorId") UUID cursorId,
            org.springframework.data.domain.Pageable pageable);
}
