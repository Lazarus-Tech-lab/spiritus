package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.VoiceTranscriptionJpaEntity;

import java.util.UUID;

/** #371: расшифровки голосовых (JPA для VoiceTranscriptionRepositoryAdapter). */
public interface JpaVoiceTranscriptionRepository extends JpaRepository<VoiceTranscriptionJpaEntity, UUID> {
}
