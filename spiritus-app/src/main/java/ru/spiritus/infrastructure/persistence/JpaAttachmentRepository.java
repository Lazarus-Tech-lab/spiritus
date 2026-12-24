package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.AttachmentJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface JpaAttachmentRepository extends JpaRepository<AttachmentJpaEntity, UUID> {
    List<AttachmentJpaEntity> findByMessageIdOrderByCreatedAtAsc(UUID messageId);
    List<AttachmentJpaEntity> findByMessageIdInOrderByCreatedAtAsc(Collection<UUID> messageIds);
    /** #511: снапшоты стикеров (kind=STICKER), не зашифрованные. */
    @org.springframework.data.jpa.repository.Query("select distinct a.storageKey from AttachmentJpaEntity a "
            + "where a.kind = ru.spiritus.domain.AttachmentKind.STICKER and a.fileName like '%.webp'")
    List<String> findStickerSnapshotWebpKeys();
    void deleteByMessageId(UUID messageId);
}
