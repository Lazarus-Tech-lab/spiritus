package ru.spiritus.media.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.media.persistence.entity.MessageJpaEntity;

import java.util.UUID;

public interface JpaMessageRepository extends JpaRepository<MessageJpaEntity, UUID> {
}
