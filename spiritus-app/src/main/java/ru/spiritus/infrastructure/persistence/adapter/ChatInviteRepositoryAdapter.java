package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.ChatInviteRepository;
import ru.spiritus.domain.ChatInvite;
import ru.spiritus.infrastructure.persistence.JpaChatInviteRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatInviteJpaEntity;

import java.util.Optional;
import java.util.UUID;

/** #53: JPA-адаптер приглашений. */
@Component
public class ChatInviteRepositoryAdapter implements ChatInviteRepository {
    private final JpaChatInviteRepository jpa;

    public ChatInviteRepositoryAdapter(JpaChatInviteRepository jpa) {
        this.jpa = jpa;
    }

    @Override public ChatInvite save(ChatInvite i) {
        return toDomain(jpa.save(new ChatInviteJpaEntity(i.getId(), i.getChatId(), i.getUserId(), i.getInvitedBy(),
                i.getRole(), i.getStatus(), i.getCreatedAt(), i.getUpdatedAt())));
    }

    @Override public Optional<ChatInvite> findByChatIdAndUserId(UUID chatId, UUID userId) {
        return jpa.findByChatIdAndUserId(chatId, userId).map(ChatInviteRepositoryAdapter::toDomain);
    }

    @Override public void deleteByChatId(UUID chatId) {
        jpa.deleteByChatId(chatId);
    }

    private static ChatInvite toDomain(ChatInviteJpaEntity e) {
        return new ChatInvite(e.getId(), e.getChatId(), e.getUserId(), e.getInvitedBy(), e.getRole(),
                e.getStatus(), e.getCreatedAt(), e.getUpdatedAt());
    }
}
