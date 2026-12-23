package ru.spiritus.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.notification.persistence.entity.UserSessionJpaEntity;

import java.util.UUID;

/** #252: чтение сессий для проверки отзыва потоков событий. */
public interface JpaUserSessionRepository extends JpaRepository<UserSessionJpaEntity, UUID> {}
