package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.ChatRestrictionRepository;
import ru.spiritus.domain.ChatRestriction;
import ru.spiritus.infrastructure.persistence.JpaChatRestrictionRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatRestrictionJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #752: JPA-адаптер ограничений участников. */
@Component
public class ChatRestrictionRepositoryAdapter implements ChatRestrictionRepository {
    private final JpaChatRestrictionRepository jpa;

    public ChatRestrictionRepositoryAdapter(JpaChatRestrictionRepository jpa) { this.jpa = jpa; }

    @Override public ChatRestriction save(ChatRestriction r) {
        return toDomain(jpa.save(new ChatRestrictionJpaEntity(r.chatId(), r.userId(), r.canSendMessages(), r.canSendMedia(),
                r.canSendPolls(), r.canSendOther(), r.restrictedBy(), r.untilDate(), r.createdAt())));
    }

    @Override public Optional<ChatRestriction> find(UUID chatId, UUID userId) {
        return jpa.findById(new ChatRestrictionJpaEntity.Key(chatId, userId)).map(ChatRestrictionRepositoryAdapter::toDomain);
    }

    @Override public void delete(UUID chatId, UUID userId) {
        jpa.findById(new ChatRestrictionJpaEntity.Key(chatId, userId)).ifPresent(jpa::delete);
    }

    @Override public List<ChatRestriction> findByChatIds(Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return List.of();
        return jpa.findByChatIdIn(chatIds).stream().map(ChatRestrictionRepositoryAdapter::toDomain).toList();
    }

    private static ChatRestriction toDomain(ChatRestrictionJpaEntity e) {
        return new ChatRestriction(e.getChatId(), e.getUserId(), e.isCanSendMessages(), e.isCanSendMedia(),
                e.isCanSendPolls(), e.isCanSendOther(), e.getRestrictedBy(), e.getUntilDate(), e.getCreatedAt());
    }
}
