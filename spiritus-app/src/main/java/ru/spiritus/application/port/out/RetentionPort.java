package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.List;

/** #313 (P1 #11): удаление служебных строк, которые иначе копятся без срока. */
public interface RetentionPort {
    /** Ключи идемпотентности очереди исходящих старше [before]. */
    int deleteSendDedupBefore(Instant before);
    /** Сессии устройств, истёкшие или отозванные раньше [before]. */
    int deleteDeadSessionsBefore(Instant before);
    /** Сессии дозагрузки, не обновлявшиеся с [before], — не больше [limit]: id и имя временного файла. */
    List<StaleUpload> findStaleUploads(Instant before, int limit);
    void deleteUploads(List<java.util.UUID> ids);

    record StaleUpload(java.util.UUID id, String tempFile) {}
}
