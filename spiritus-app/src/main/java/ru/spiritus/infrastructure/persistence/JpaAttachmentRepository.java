package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.AttachmentJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaAttachmentRepository extends JpaRepository<AttachmentJpaEntity, UUID> {
    List<AttachmentJpaEntity> findByMessageIdOrderByCreatedAtAsc(UUID messageId);
    void deleteByMessageId(UUID messageId);
}
