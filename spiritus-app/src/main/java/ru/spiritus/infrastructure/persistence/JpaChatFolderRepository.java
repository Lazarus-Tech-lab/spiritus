package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatFolderJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaChatFolderRepository extends JpaRepository<ChatFolderJpaEntity, UUID> {
    List<ChatFolderJpaEntity> findByUserIdOrderBySortOrderAscCreatedAtAsc(UUID userId);
    long countByUserId(UUID userId);
}
