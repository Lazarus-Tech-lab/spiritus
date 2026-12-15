package ru.spiritus.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.notification.persistence.entity.UserJpaEntity;

import java.util.UUID;

public interface JpaUserRepository extends JpaRepository<UserJpaEntity, UUID> {
}
