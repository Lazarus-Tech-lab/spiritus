package ru.spiritus.application.port.out;

import ru.spiritus.domain.UploadSession;

import java.util.Optional;
import java.util.UUID;

/** Порт: сессии resumable-загрузки (#84, arch_repo_attachment). */
public interface UploadSessionRepository {
    UploadSession save(UploadSession session);
    Optional<UploadSession> findById(UUID id);
    void delete(UploadSession session);
}
