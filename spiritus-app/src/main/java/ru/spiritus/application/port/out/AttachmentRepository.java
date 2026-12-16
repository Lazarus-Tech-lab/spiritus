package ru.spiritus.application.port.out;

import ru.spiritus.domain.Attachment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Порт: AttachmentRepository (arch_repo_attachment). */
public interface AttachmentRepository {
    Attachment save(Attachment attachment);
    Optional<Attachment> findById(UUID id);
    List<Attachment> findByMessageId(UUID messageId);
    /** Батч вложений сразу для нескольких сообщений (устранение N+1 в ленте). */
    List<Attachment> findByMessageIds(java.util.Collection<UUID> messageIds);
    void delete(Attachment attachment);
}
