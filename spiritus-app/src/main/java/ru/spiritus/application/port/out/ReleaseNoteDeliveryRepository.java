package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** #697: учёт доставленных заметок «Что нового» (версия, доставленная на любой платформе, повторно не шлётся). */
public interface ReleaseNoteDeliveryRepository {
    /** Версии, учтённые у пользователя на любой платформе. */
    Set<String> deliveredVersions(UUID userId);

    /**
     * В одной транзакции под блокировкой строки пользователя (FOR UPDATE — отчёты с разных платформ
     * сериализуются): выбрать {@code selector}-ом версии к доставке из уже учтённых и записать их.
     * Возвращает записанные версии (пусто — делать нечего).
     */
    List<String> claim(UUID userId, String platform, Function<Set<String>, List<String>> selector, Instant now);

    void deleteAll(UUID userId, String platform, Collection<String> versions);
}
