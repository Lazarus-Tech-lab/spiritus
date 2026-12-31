package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.UUID;

/** #691: ограничение «справка от @spiritus не чаще раза в сутки». */
public interface SystemHelpReplyRepository {
    /** Условный UPSERT: true — запись создана/обновлена (справку слать), false — слали позже {@code threshold}. */
    boolean tryAcquire(UUID userId, Instant now, Instant threshold);
}
