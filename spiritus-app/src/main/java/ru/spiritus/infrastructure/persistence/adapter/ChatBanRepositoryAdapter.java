package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.ChatBanRepository;
import ru.spiritus.domain.ChatBan;
import ru.spiritus.infrastructure.persistence.JpaChatBanRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatBanJpaEntity;

import java.util.Optional;
import java.util.UUID;

/** #748: JPA-адаптер банов. */
@Component
public class ChatBanRepositoryAdapter implements ChatBanRepository {
    private final JpaChatBanRepository jpa;

    public ChatBanRepositoryAdapter(JpaChatBanRepository jpa) { this.jpa = jpa; }

    @Override public ChatBan save(ChatBan b) {
        return toDomain(jpa.save(new ChatBanJpaEntity(b.chatId(), b.userId(), b.bannedBy(), b.untilDate(), b.createdAt())));
    }

    @Override public Optional<ChatBan> find(UUID chatId, UUID userId) {
        return jpa.findById(new ChatBanJpaEntity.Key(chatId, userId)).map(ChatBanRepositoryAdapter::toDomain);
    }

    @Override public void delete(UUID chatId, UUID userId) {
        jpa.findById(new ChatBanJpaEntity.Key(chatId, userId)).ifPresent(jpa::delete);
    }

    @Override public void deleteByChatId(UUID chatId) { jpa.deleteByChatId(chatId); }

    private static ChatBan toDomain(ChatBanJpaEntity e) {
        return new ChatBan(e.getChatId(), e.getUserId(), e.getBannedBy(), e.getUntilDate(), e.getCreatedAt());
    }
}
