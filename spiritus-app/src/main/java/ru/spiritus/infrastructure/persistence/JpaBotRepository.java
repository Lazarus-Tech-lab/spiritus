package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.BotJpaEntity;

import java.util.UUID;

/** #690: боты. */
public interface JpaBotRepository extends JpaRepository<BotJpaEntity, UUID> {
}
