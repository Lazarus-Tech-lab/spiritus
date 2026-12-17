package ru.spiritus.application.port.out;

import ru.spiritus.domain.PushRegistration;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Порт: PushRegistrationRepository (#11: UnifiedPush-регистрации пользователя). */
public interface PushRegistrationRepository {
    PushRegistration save(PushRegistration registration);
    List<PushRegistration> findByUserId(UUID userId);
    Optional<PushRegistration> findByUserIdAndEndpoint(UUID userId, String endpoint);
    long countByUserId(UUID userId);
    void deleteByIdAndUserId(UUID id, UUID userId);
}