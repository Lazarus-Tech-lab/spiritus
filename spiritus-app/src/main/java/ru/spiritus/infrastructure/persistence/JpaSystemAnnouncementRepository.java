package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.SystemAnnouncementJpaEntity;

public interface JpaSystemAnnouncementRepository extends JpaRepository<SystemAnnouncementJpaEntity, String> {}
