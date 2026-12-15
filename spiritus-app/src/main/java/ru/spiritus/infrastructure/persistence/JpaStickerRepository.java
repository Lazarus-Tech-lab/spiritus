package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.StickerJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaStickerRepository extends JpaRepository<StickerJpaEntity, UUID> {
    List<StickerJpaEntity> findByPackIdAndDeletedAtIsNullOrderBySortOrderAscCreatedAtAsc(UUID packId);
    long countByPackIdAndDeletedAtIsNull(UUID packId);
}
