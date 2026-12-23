package ru.spiritus.application.port.out;

import ru.spiritus.domain.PrivacyException;

import java.util.List;
import java.util.UUID;

/** #332: исключения настроек приватности. */
public interface PrivacyExceptionRepository {
    List<PrivacyException> findByOwner(UUID ownerId, String setting);
    /** Заменить все исключения настройки [setting] владельца. */
    void replaceAll(UUID ownerId, String setting, List<PrivacyException> exceptions);
}
