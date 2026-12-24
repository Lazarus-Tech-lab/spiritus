package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.InviteLinkRepository;
import ru.spiritus.domain.InviteLink;
import ru.spiritus.infrastructure.persistence.JpaInviteLinkRepository;
import ru.spiritus.infrastructure.persistence.entity.InviteLinkJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #30 */
@Component
public class InviteLinkRepositoryAdapter implements InviteLinkRepository {
    private final JpaInviteLinkRepository jpa;

    public InviteLinkRepositoryAdapter(JpaInviteLinkRepository jpa) {
        this.jpa = jpa;
    }

    @Override public InviteLink save(InviteLink l) {
        return toDomain(jpa.save(new InviteLinkJpaEntity(l.getId(), l.getChatId(), l.getToken(), l.getCreatedBy(),
                l.getExpiresAt(), l.getUsageLimit(), l.getUsageCount(), l.getRevokedAt(), l.getCreatedAt())));
    }

    @Override public Optional<InviteLink> findByToken(String token) {
        return jpa.findByToken(token).map(InviteLinkRepositoryAdapter::toDomain);
    }

    @Override public Optional<InviteLink> findByIdAndChatId(UUID id, UUID chatId) {
        return jpa.findByIdAndChatId(id, chatId).map(InviteLinkRepositoryAdapter::toDomain);
    }

    @Override public List<InviteLink> findByChatId(UUID chatId) {
        return jpa.findByChatIdOrderByCreatedAtDesc(chatId).stream().map(InviteLinkRepositoryAdapter::toDomain).toList();
    }

    @Override public void revoke(UUID id, Instant now) {
        jpa.revoke(id, now);
    }

    @Override public boolean tryConsume(UUID id, Instant now) {
        return jpa.consume(id, now) > 0;
    }

    private static InviteLink toDomain(InviteLinkJpaEntity e) {
        return new InviteLink(e.getId(), e.getChatId(), e.getToken(), e.getCreatedBy(), e.getExpiresAt(),
                e.getUsageLimit(), e.getUsageCount(), e.getRevokedAt(), e.getCreatedAt());
    }
}
