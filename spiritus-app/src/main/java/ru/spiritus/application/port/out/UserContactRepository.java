package ru.spiritus.application.port.out;

import java.util.List;
import java.util.UUID;

/** Порт #504: контакты пользователя. */
public interface UserContactRepository {
    boolean exists(UUID ownerId, UUID contactId);
    /** Идемпотентно: повторное добавление ничего не меняет. */
    void add(UUID ownerId, UUID contactId);
    void remove(UUID ownerId, UUID contactId);
    /** Идентификаторы всех контактов владельца — одним запросом. */
    List<UUID> findContactIds(UUID ownerId);
}
