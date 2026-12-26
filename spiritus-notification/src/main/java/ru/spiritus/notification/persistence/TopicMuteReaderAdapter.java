package ru.spiritus.notification.persistence;

import org.springframework.stereotype.Repository;
import ru.spiritus.notification.port.out.TopicMuteReader;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** #621: mute темы форума для получателей сообщения. */
@Repository
public class TopicMuteReaderAdapter implements TopicMuteReader {
    private final JpaTopicMuteRepository jpa;

    public TopicMuteReaderAdapter(JpaTopicMuteRepository jpa) { this.jpa = jpa; }

    @Override public Map<UUID, Instant> mutedUntilByUserId(UUID messageId, UUID chatId) {
        Map<UUID, Instant> out = new HashMap<>();
        for (Object[] row : jpa.activeMutes(messageId, chatId, Instant.now())) out.put((UUID) row[0], (Instant) row[1]);
        return out;
    }
}
