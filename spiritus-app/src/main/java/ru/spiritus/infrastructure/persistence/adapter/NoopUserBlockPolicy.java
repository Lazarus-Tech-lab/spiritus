package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.UserBlockPolicy;

import java.util.UUID;

/** #465: заглушка — блокировок в проекте нет; заменить реализацией в задаче про блокировки. */
@Component
public class NoopUserBlockPolicy implements UserBlockPolicy {
    @Override public boolean isBlocked(UUID callerId, UUID calleeId) { return false; }
}
