package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #371: расшифровки голосовых (одна на вложение). */
public interface VoiceTranscriptionRepository {
    record Row(UUID attachmentId, String status, String text, Instant updatedAt) {}

    Optional<Row> find(UUID attachmentId);
    List<Row> findAll(Collection<UUID> attachmentIds);
    void save(Row row);
}
