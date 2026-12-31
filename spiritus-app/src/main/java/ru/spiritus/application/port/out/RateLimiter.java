package ru.spiritus.application.port.out;

import java.time.Duration;

/** Счётчик запросов с фиксированным окном (#715). */
public interface RateLimiter {
    /** true — запрос в пределах лимита (и учтён); false — лимит на окне исчерпан. Сбой хранилища — true (fail-open). */
    boolean tryAcquire(String key, int limit, Duration window);
}
