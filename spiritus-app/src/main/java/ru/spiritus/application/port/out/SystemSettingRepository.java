package ru.spiritus.application.port.out;

import ru.spiritus.domain.SystemSetting;

import java.util.Optional;

/** Порт: SystemSettingRepository (arch_repo_settings) — singleton-строка настроек. */
public interface SystemSettingRepository {
    Optional<SystemSetting> findByKey(String key);
    SystemSetting save(SystemSetting setting);
}
