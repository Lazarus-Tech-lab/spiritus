package ru.spiritus.media.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.media.persistence.entity.ChatJpaEntity;

import java.util.UUID;

public interface JpaChatRepository extends JpaRepository<ChatJpaEntity, UUID> {
}
