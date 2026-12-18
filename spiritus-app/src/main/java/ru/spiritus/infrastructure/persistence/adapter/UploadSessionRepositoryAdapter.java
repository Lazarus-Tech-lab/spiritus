package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.UploadSessionRepository;
import ru.spiritus.domain.UploadSession;
import ru.spiritus.infrastructure.persistence.JpaUploadSessionRepository;
import ru.spiritus.infrastructure.persistence.entity.UploadSessionJpaEntity;

import java.util.Optional;
import java.util.UUID;

/** #84: JPA-адаптер сессий дозагрузки. */
@Repository
public class UploadSessionRepositoryAdapter implements UploadSessionRepository {
    private final JpaUploadSessionRepository jpa;

    public UploadSessionRepositoryAdapter(JpaUploadSessionRepository jpa) {
        this.jpa = jpa;
    }

    @Override public UploadSession save(UploadSession session) {
        return toDomain(jpa.save(toEntity(session)));
    }

    @Override public Optional<UploadSession> findById(UUID id) {
        return jpa.findById(id).map(UploadSessionRepositoryAdapter::toDomain);
    }

    @Override public void delete(UploadSession session) {
        jpa.deleteById(session.getId());
    }

    static UploadSessionJpaEntity toEntity(UploadSession s) {
        return new UploadSessionJpaEntity(s.getId(), s.getUserId(), s.getFileName(), s.getContentType(),
                s.getKind(), s.getDurationSec(), s.getWaveform(), s.getTotalSize(), s.getReceivedSize(),
                s.getTempFile(), s.getStatus(), s.getCreatedAt(), s.getUpdatedAt());
    }

    static UploadSession toDomain(UploadSessionJpaEntity e) {
        return new UploadSession(e.getId(), e.getUserId(), e.getFileName(), e.getContentType(), e.getKind(),
                e.getDurationSec(), e.getWaveform(), e.getTotalSize(), e.getReceivedSize(), e.getTempFile(),
                e.getStatus(), e.getCreatedAt(), e.getUpdatedAt());
    }
}
