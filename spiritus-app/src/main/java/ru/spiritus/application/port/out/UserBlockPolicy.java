package ru.spiritus.application.port.out;

import java.util.UUID;

/**
 * Порт #465: блокировки пользователей. В проекте блокировок пока нет — реализация по умолчанию всегда «не заблокирован»;
 * реальная проверка появится в задаче про блокировки. Для звонков отказ неотличим от приватности (403 err_call_privacy).
 */
public interface UserBlockPolicy {
    /** true — callee заблокировал caller (или наоборот) и звонок невозможен. */
    boolean isBlocked(UUID callerId, UUID calleeId);
}
