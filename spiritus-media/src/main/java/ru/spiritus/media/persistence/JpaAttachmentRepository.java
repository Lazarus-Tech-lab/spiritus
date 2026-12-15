package ru.spiritus.media.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.media.persistence.entity.AttachmentJpaEntity;

import java.util.UUID;

public interface JpaAttachmentRepository extends JpaRepository<AttachmentJpaEntity, UUID> {
}
