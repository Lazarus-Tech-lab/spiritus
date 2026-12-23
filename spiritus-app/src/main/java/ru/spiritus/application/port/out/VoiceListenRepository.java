package ru.spiritus.application.port.out;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #351: прослушивания голосовых и кружков. */
public interface VoiceListenRepository {
    /** Отметить (повтор — без изменений); true — отметка новая. */
    boolean mark(UUID attachmentId, UUID userId);
    /** Пары (вложение, слушатель) для набора вложений. */
    List<UUID[]> listeners(Collection<UUID> attachmentIds);
}
