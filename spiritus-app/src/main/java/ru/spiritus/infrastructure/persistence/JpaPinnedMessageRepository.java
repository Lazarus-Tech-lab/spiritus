package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.PinnedMessageJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #7: закреплённые сообщения (одно на чат). */
public interface JpaPinnedMessageRepository extends JpaRepository<PinnedMessageJpaEntity, UUID> {
    List<PinnedMessageJpaEntity> findByChatIdIn(Collection<UUID> chatIds);
}
