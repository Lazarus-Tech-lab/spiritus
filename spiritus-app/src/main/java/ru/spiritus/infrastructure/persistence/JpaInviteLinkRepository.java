package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.InviteLinkJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #30: ссылки-приглашения. */
public interface JpaInviteLinkRepository extends JpaRepository<InviteLinkJpaEntity, UUID> {
    Optional<InviteLinkJpaEntity> findByToken(String token);
    Optional<InviteLinkJpaEntity> findByIdAndChatId(UUID id, UUID chatId);
    List<InviteLinkJpaEntity> findByChatIdOrderByCreatedAtDesc(UUID chatId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update InviteLinkJpaEntity l set l.revokedAt = :now where l.id = :id and l.revokedAt is null")
    int revoke(@Param("id") UUID id, @Param("now") Instant now);

    /** Условный UPDATE: лимит не превышается при параллельных вступлениях. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update InviteLinkJpaEntity l set l.usageCount = l.usageCount + 1 where l.id = :id and l.revokedAt is null "
            + "and (l.expiresAt is null or l.expiresAt > :now) "
            + "and (l.usageLimit is null or l.usageCount < l.usageLimit)")
    int consume(@Param("id") UUID id, @Param("now") Instant now);
}
