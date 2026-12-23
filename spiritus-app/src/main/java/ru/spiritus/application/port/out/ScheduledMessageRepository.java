package ru.spiritus.application.port.out;

import ru.spiritus.domain.ScheduledMessage;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #26 (B13): хранилище отложенных сообщений. */
public interface ScheduledMessageRepository {
    ScheduledMessage save(ScheduledMessage message);

    Optional<ScheduledMessage> findById(UUID id);

    /** Мои ожидающие в чате, по sendAt по возрастанию. */
    List<ScheduledMessage> findPending(UUID authorId, UUID chatId);

    /** Id пора отправлять: PENDING с sendAt ≤ now, а также зависшие в SENDING с updatedAt ≤ staleBefore. */
    List<UUID> findDueIds(Instant now, Instant staleBefore, int limit);

    /** Атомарно перевести PENDING/зависший SENDING в SENDING; false — запись уже взял другой экземпляр. */
    boolean claim(UUID id, Instant now, Instant staleBefore);

    /** Условно (только если ещё PENDING): новый текст и/или время; false — запись уже взята планировщиком/отменена. */
    boolean editIfPending(UUID id, String body, Instant sendAt, Instant now);

    /** Условно (только если ещё PENDING): отменить; false — уже не PENDING. */
    boolean cancelIfPending(UUID id, Instant now);

    void markSent(UUID id, UUID messageId, Instant now);

    void markFailed(UUID id, String error, Instant now);
}
