package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.VoiceListenJpaEntity;

import java.util.Collection;
import java.util.List;

/** #351: прослушивания. */
public interface JpaVoiceListenRepository extends JpaRepository<VoiceListenJpaEntity, VoiceListenJpaEntity.Key> {
    List<VoiceListenJpaEntity> findByAttachmentIdIn(Collection<java.util.UUID> attachmentIds);
}
