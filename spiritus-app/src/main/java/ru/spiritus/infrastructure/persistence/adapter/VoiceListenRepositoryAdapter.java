package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.VoiceListenRepository;
import ru.spiritus.infrastructure.persistence.JpaVoiceListenRepository;
import ru.spiritus.infrastructure.persistence.entity.VoiceListenJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #351: адаптер прослушиваний. */
@Component
public class VoiceListenRepositoryAdapter implements VoiceListenRepository {
    private final JpaVoiceListenRepository jpa;

    public VoiceListenRepositoryAdapter(JpaVoiceListenRepository jpa) { this.jpa = jpa; }

    @Override public boolean mark(UUID attachmentId, UUID userId) {
        var key = new VoiceListenJpaEntity.Key(attachmentId, userId);
        if (jpa.existsById(key)) return false;
        jpa.save(new VoiceListenJpaEntity(attachmentId, userId, Instant.now()));
        return true;
    }

    @Override public List<UUID[]> listeners(Collection<UUID> attachmentIds) {
        if (attachmentIds.isEmpty()) return List.of();
        return jpa.findByAttachmentIdIn(attachmentIds).stream().map(e -> new UUID[]{e.getAttachmentId(), e.getUserId()}).toList();
    }
}
