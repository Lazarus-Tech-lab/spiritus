package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.UserStickerPackJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaUserStickerPackRepository extends JpaRepository<UserStickerPackJpaEntity, UUID> {
    Optional<UserStickerPackJpaEntity> findByUserIdAndPackId(UUID userId, UUID packId);
    List<UserStickerPackJpaEntity> findByUserIdOrderBySortOrderAscAddedAtAsc(UUID userId);
    long countByUserId(UUID userId);
}
