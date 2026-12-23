package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.LinkPreviewJpaEntity;

import java.util.UUID;

public interface JpaLinkPreviewRepository extends JpaRepository<LinkPreviewJpaEntity, UUID> {}
