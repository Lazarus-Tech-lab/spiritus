package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.ChatJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface JpaChatRepository extends JpaRepository<ChatJpaEntity, UUID> {

    /** #690: +1 к счётчику сообщений чата (нативно: bulk-JPQL по non-updatable колонке ненадёжен); блокирует строку до коммита. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query(value = "update chats set message_seq = message_seq + 1 where id = :id", nativeQuery = true)
    int bumpMessageSeq(@Param("id") UUID id);

    @Query(value = "select message_seq from chats where id = :id", nativeQuery = true)
    Long currentMessageSeq(@Param("id") UUID id);

    /** #575: условный UPDATE одним запросом, без SELECT FOR UPDATE; строка не трогается, если updated_at свежее порога. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("update ChatJpaEntity c set c.updatedAt = :ts where c.id = :id and c.updatedAt < :threshold")
    int touchIfStale(@Param("id") UUID id, @Param("ts") Instant ts, @Param("threshold") Instant threshold);

    /** #575: «хвостовой» touch спустя 5 с — догоняет updated_at до времени последнего пропущенного сообщения. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("update ChatJpaEntity c set c.updatedAt = :ts where c.id = :id and c.updatedAt < :ts")
    int touchAtLeast(@Param("id") UUID id, @Param("ts") Instant ts);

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
