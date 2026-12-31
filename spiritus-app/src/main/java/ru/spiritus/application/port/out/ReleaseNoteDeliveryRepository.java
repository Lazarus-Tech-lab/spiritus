package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** #697: учёт доставленных заметок «Что нового» (версия, доставленная на любой платформе, повторно не шлётся). */
public interface ReleaseNoteDeliveryRepository {
    /** Версии, учтённые у пользователя на любой платформе. */
    Set<String> deliveredVersions(UUID userId);

    /** Атомарно учесть версии; false — хотя бы одна уже учтена (параллельный запрос), ничего не записано. */
    boolean tryInsertAll(UUID userId, String platform, Collection<String> versions, Instant now);

    void deleteAll(UUID userId, String platform, Collection<String> versions);
}
