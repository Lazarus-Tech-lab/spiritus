package ru.spiritus.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.BotJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #690: боты. */
public interface JpaBotRepository extends JpaRepository<BotJpaEntity, UUID> {
    List<BotJpaEntity> findByOwnerIdOrderByCreatedAtAsc(UUID ownerId);
    long countByOwnerId(UUID ownerId);
    Optional<BotJpaEntity> findByTokenHash(String tokenHash);
    @org.springframework.data.jpa.repository.Query("select b.userId from BotJpaEntity b")
    List<UUID> findAllUserIds();
    Page<BotJpaEntity> findByOwnerIdIsNotNull(Pageable pageable);
}
