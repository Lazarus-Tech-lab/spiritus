package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.StickerJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaStickerRepository extends JpaRepository<StickerJpaEntity, UUID> {
    List<StickerJpaEntity> findByPackIdAndDeletedAtIsNullOrderBySortOrderAscCreatedAtAsc(UUID packId);
    long countByPackIdAndDeletedAtIsNull(UUID packId);

    @org.springframework.data.jpa.repository.Query("select s.packId, count(s) from StickerJpaEntity s where s.packId in :packIds and s.deletedAt is null group by s.packId")
    List<Object[]> countActiveByPackIds(@org.springframework.data.repository.query.Param("packIds") java.util.Collection<UUID> packIds);
}
