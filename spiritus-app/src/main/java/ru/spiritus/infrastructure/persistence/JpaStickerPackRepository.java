package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.StickerPackJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaStickerPackRepository extends JpaRepository<StickerPackJpaEntity, UUID> {
    List<StickerPackJpaEntity> findByOwnerIdAndDeletedAtIsNull(UUID ownerId);
    List<StickerPackJpaEntity> findByIsPublicTrueAndDeletedAtIsNullOrderByUpdatedAtDesc();
    List<StickerPackJpaEntity> findByIsPublicTrueAndDeletedAtIsNullAndTitleIsContainingIgnoreCaseOrderByUpdatedAtDesc(String search);
}
