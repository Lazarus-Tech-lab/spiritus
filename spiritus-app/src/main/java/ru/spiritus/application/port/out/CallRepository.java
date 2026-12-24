package ru.spiritus.application.port.out;

import ru.spiritus.domain.Call;
import ru.spiritus.domain.CallEndReason;
import ru.spiritus.domain.CallState;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Порт #465: звонки. Переходы состояния — только условным UPDATE (WHERE status = from), возвращают, выиграл ли вызов:
 * побочные эффекты (бабл, события) делает только выигравший.
 */
public interface CallRepository {
    Call save(Call call);
    Optional<Call> findById(UUID id);

    /** RINGING → ACTIVE (calleeSessionId, answeredAt). */
    boolean accept(UUID id, UUID calleeSessionId, Instant now);
    /** from → ENDED(reason, endedAt). */
    boolean end(UUID id, CallState from, CallEndReason reason, Instant now);
    /** video_used = true; идемпотентно. */
    void markVideoUsed(UUID id);
    void attachMessage(UUID id, UUID messageId);

    /** Звонок пользователя в RINGING/ACTIVE (самый свежий) — для BUSY и «догона» после потери SSE. */
    Optional<Call> findActiveFor(UUID userId);
    /** История: новые сверху; курсор — (createdAt, id) последнего элемента предыдущей страницы. */
    List<Call> findHistory(UUID userId, Instant cursorCreatedAt, UUID cursorId, int limit);
    /** Звонки в RINGING, созданные раньше порога. */
    List<Call> findRingingCreatedBefore(Instant threshold);
    /** Звонки в ACTIVE, отвеченные раньше порога (страховка от зависших). */
    List<Call> findActiveAnsweredBefore(Instant threshold);
    /** Звонки-источники баблов: message_id → звонок. */
    Map<UUID, Call> findByMessageIds(Collection<UUID> messageIds);
    boolean existsByMessageId(UUID messageId);
}
