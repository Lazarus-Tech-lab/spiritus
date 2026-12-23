package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.ChatBackgroundRepository;
import ru.spiritus.domain.ChatBackground;
import ru.spiritus.infrastructure.persistence.JpaChatBackgroundRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatBackgroundJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #318: адаптер фонов чатов. */
@Component
public class ChatBackgroundRepositoryAdapter implements ChatBackgroundRepository {
    private final JpaChatBackgroundRepository jpa;

    public ChatBackgroundRepositoryAdapter(JpaChatBackgroundRepository jpa) { this.jpa = jpa; }

    @Override public List<ChatBackground> findByUser(UUID userId) {
        return jpa.findByUserId(userId).stream().map(ChatBackgroundRepositoryAdapter::toDomain).toList();
    }

    @Override public Optional<ChatBackground> find(UUID userId, UUID chatId) {
        return (chatId == null ? jpa.findByUserIdAndChatIdIsNull(userId) : jpa.findByUserIdAndChatId(userId, chatId))
                .map(ChatBackgroundRepositoryAdapter::toDomain);
    }

    @Override public ChatBackground save(ChatBackground b) {
        return toDomain(jpa.save(new ChatBackgroundJpaEntity(b.getId(), b.getUserId(), b.getChatId(), b.getSpec(), b.getUpdatedAt())));
    }

    @Override @Transactional
    public void delete(UUID userId, UUID chatId) {
        (chatId == null ? jpa.findByUserIdAndChatIdIsNull(userId) : jpa.findByUserIdAndChatId(userId, chatId)).ifPresent(jpa::delete);
    }

    private static ChatBackground toDomain(ChatBackgroundJpaEntity e) {
        return new ChatBackground(e.getId(), e.getUserId(), e.getChatId(), e.getSpec(), e.getUpdatedAt());
    }
}
