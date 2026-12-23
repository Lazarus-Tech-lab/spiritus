package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.VoiceTranscriptionRepository;
import ru.spiritus.infrastructure.persistence.JpaVoiceTranscriptionRepository;
import ru.spiritus.infrastructure.persistence.entity.VoiceTranscriptionJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #371: адаптер расшифровок. */
@Component
public class VoiceTranscriptionRepositoryAdapter implements VoiceTranscriptionRepository {
    private final JpaVoiceTranscriptionRepository jpa;

    public VoiceTranscriptionRepositoryAdapter(JpaVoiceTranscriptionRepository jpa) { this.jpa = jpa; }

    @Override public Optional<Row> find(UUID id) { return jpa.findById(id).map(VoiceTranscriptionRepositoryAdapter::row); }
    @Override public List<Row> findAll(Collection<UUID> ids) { return ids.isEmpty() ? List.of() : jpa.findAllById(ids).stream().map(VoiceTranscriptionRepositoryAdapter::row).toList(); }
    @Override public void save(Row r) { jpa.save(new VoiceTranscriptionJpaEntity(r.attachmentId(), r.status(), r.text(), r.updatedAt())); }

    private static Row row(VoiceTranscriptionJpaEntity e) { return new Row(e.getAttachmentId(), e.getStatus(), e.getText(), e.getUpdatedAt()); }
}
