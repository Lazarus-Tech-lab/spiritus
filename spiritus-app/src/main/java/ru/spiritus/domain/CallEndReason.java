package ru.spiritus.domain;

/** Причина завершения звонка (#465). */
public enum CallEndReason {
    /** Callee отклонил. */
    DECLINED,
    /** Прервали до ответа. */
    CANCELLED,
    /** Никто не ответил за 45 с. */
    MISSED,
    /** Собеседник уже в другом звонке. */
    BUSY,
    /** Был разговор и обычное завершение. */
    COMPLETED,
    /** Технический сбой (ICE failed и т.п.) либо зависший звонок. */
    FAILED
}
