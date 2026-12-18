package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.domain.Attachment;
import ru.spiritus.infrastructure.persistence.JpaAttachmentRepository;
import ru.spiritus.infrastructure.persistence.entity.AttachmentJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AttachmentRepositoryAdapter implements AttachmentRepository {
    private final JpaAttachmentRepository jpa;

    public AttachmentRepositoryAdapter(JpaAttachmentRepository jpa) { this.jpa = jpa; }

    @Override public Attachment save(Attachment attachment) {
        return toDomain(jpa.save(toEntity(attachment)));
    }
    @Override public Optional<Attachment> findById(UUID id) {
        return jpa.findById(id).map(AttachmentRepositoryAdapter::toDomain);
    }
    @Override public List<Attachment> findByMessageId(UUID messageId) {
        return jpa.findByMessageIdOrderByCreatedAtAsc(messageId).stream()
                .map(AttachmentRepositoryAdapter::toDomain).toList();
    }
    @Override public List<Attachment> findByMessageIds(java.util.Collection<UUID> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return List.of();
        return jpa.findByMessageIdInOrderByCreatedAtAsc(messageIds).stream()
                .map(AttachmentRepositoryAdapter::toDomain).toList();
    }
    @Override public void delete(Attachment attachment) {
        jpa.deleteById(attachment.getId());
    }

    static AttachmentJpaEntity toEntity(Attachment a) {
        AttachmentJpaEntity e = new AttachmentJpaEntity(a.getId(), a.getMessageId(), a.getUploaderId(), a.getKind(), a.getFileName(),
                a.getContentType(), a.getSizeBytes(), a.getDurationSec(), a.getStickerId(), a.getStickerPackId(),
                a.getProcessingStatus(), a.getProcessedStorageKey(), a.getProcessedContentType(), a.getProcessedSizeBytes(),
                a.getStorageKey(), a.getCreatedAt());
        e.setWaveform(a.getWaveform());
        e.setThumbStorageKey(a.getThumbStorageKey());
        e.setThumbContentType(a.getThumbContentType());
        e.setThumbSizeBytes(a.getThumbSizeBytes());
        return e;
    }
    static Attachment toDomain(AttachmentJpaEntity e) {
        Attachment a = new Attachment(e.getId(), e.getMessageId(), e.getUploaderId(), e.getKind(), e.getFileName(),
                e.getContentType(), e.getSizeBytes(), e.getDurationSec(), e.getStickerId(), e.getStickerPackId(),
                e.getProcessingStatus(), e.getProcessedStorageKey(), e.getProcessedContentType(), e.getProcessedSizeBytes(),
                e.getStorageKey(), e.getCreatedAt());
        // Значение уже валидировано при записи; битое в БД не должно ронять чтение.
        try {
            a.setWaveform(e.getWaveform());
        } catch (IllegalArgumentException ignored) {
            // без волны
        }
        a.setThumbStorageKey(e.getThumbStorageKey());
        a.setThumbContentType(e.getThumbContentType());
        a.setThumbSizeBytes(e.getThumbSizeBytes());
        return a;
    }
}
