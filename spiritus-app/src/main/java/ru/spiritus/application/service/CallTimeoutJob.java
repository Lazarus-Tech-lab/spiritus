package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.CallRepository;
import ru.spiritus.domain.Call;
import ru.spiritus.domain.CallEndReason;
import ru.spiritus.domain.CallState;

import java.time.Instant;

/**
 * #465: RINGING старше 45 с → ENDED/MISSED; зависший ACTIVE (старше 4 ч) → ENDED/FAILED.
 * Каждый звонок закрывается отдельной транзакцией через тот же условный переход, что и ручные: гонка с accept/hangup безопасна.
 */
@Component
public class CallTimeoutJob {
    private static final Logger log = LoggerFactory.getLogger(CallTimeoutJob.class);
    private final CallRepository calls;
    private final CallService service;

    public CallTimeoutJob(CallRepository calls, CallService service) {
        this.calls = calls;
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${spiritus.calls.timeout-check-ms:5000}")
    public void tick() {
        try {
            run(Instant.now());
        } catch (RuntimeException e) {
            log.warn("call timeout job failed: {}", e.getMessage());
        }
    }

    /** @return сколько звонков закрыто; now передаётся явно — тесты сдвигают время. */
    public int run(Instant now) {
        int closed = 0;
        for (Call c : calls.findRingingCreatedBefore(now.minus(CallService.RING_TIMEOUT))) {
            if (safeExpire(c, CallState.RINGING, CallEndReason.MISSED, now)) closed++;
        }
        for (Call c : calls.findActiveAnsweredBefore(now.minus(CallService.MAX_ACTIVE))) {
            if (safeExpire(c, CallState.ACTIVE, CallEndReason.FAILED, now)) closed++;
        }
        return closed;
    }

    private boolean safeExpire(Call c, CallState from, CallEndReason reason, Instant now) {
        try {
            return service.expire(c.getId(), from, reason, now);
        } catch (RuntimeException e) {
            log.warn("failed to expire call {}: {}", c.getId(), e.getMessage());
            return false;
        }
    }
}
