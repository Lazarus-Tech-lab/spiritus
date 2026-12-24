package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.StickerJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaStickerRepository extends JpaRepository<StickerJpaEntity, UUID> {
    List<StickerJpaEntity> findByPackIdAndDeletedAtIsNullOrderBySortOrderAscCreatedAtAsc(UUID packId);
    org.springframework.data.domain.Page<StickerJpaEntity> findByContentType(String contentType, org.springframework.data.domain.Pageable pageable);
    long countByPackIdAndDeletedAtIsNull(UUID packId);

    /** #511: точечно поднять rev, не затирая параллельные правки name/emojis. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Query("update StickerJpaEntity s set s.rev = case when s.rev < 1 then 1 else s.rev end where s.id = :id")
    int bumpRev(@org.springframework.data.repository.query.Param("id") UUID id);

    @org.springframework.data.jpa.repository.Query("select s.packId, count(s) from StickerJpaEntity s where s.packId in :packIds and s.deletedAt is null group by s.packId")
    List<Object[]> countActiveByPackIds(@org.springframework.data.repository.query.Param("packIds") java.util.Collection<UUID> packIds);
}
