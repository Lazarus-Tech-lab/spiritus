package ru.spiritus.notification.persistence;

import org.springframework.stereotype.Repository;
import ru.spiritus.notification.persistence.entity.ChatParticipantJpaEntity;
import ru.spiritus.notification.port.out.ChatParticipantReader;

import java.util.List;
import java.util.UUID;

@Repository
public class ChatParticipantReaderAdapter implements ChatParticipantReader {
    private final JpaChatParticipantRepository jpa;

    public ChatParticipantReaderAdapter(JpaChatParticipantRepository jpa) { this.jpa = jpa; }

    @Override public List<UUID> findUserIdsByChatId(UUID chatId) {
        return jpa.findByChatId(chatId).stream().map(ChatParticipantJpaEntity::getUserId).toList();
    }

    @Override public List<UUID> findCoParticipantUserIds(UUID userId) {
        List<UUID> ids = jpa.findCoParticipantUserIds(userId);
        return ids != null && !ids.isEmpty() ? ids : List.of(userId);
    }
}
