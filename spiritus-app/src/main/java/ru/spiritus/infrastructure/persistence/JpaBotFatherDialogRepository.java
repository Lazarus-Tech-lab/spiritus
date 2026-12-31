package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.BotFatherDialogJpaEntity;

import java.util.UUID;

/** #694: диалоги @botfather. */
public interface JpaBotFatherDialogRepository extends JpaRepository<BotFatherDialogJpaEntity, UUID> {
}
