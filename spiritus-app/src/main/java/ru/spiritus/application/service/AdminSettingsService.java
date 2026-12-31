package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.SystemSettingRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.SystemSetting;
import ru.spiritus.domain.User;

import java.time.Instant;
import java.util.UUID;

/** AdminSettingsService: настройки платформы (только ADMIN), лимит загрузки 1–4096 МБ (4 ГБ) по умолчанию 4096. */
@Service
public class AdminSettingsService {
    private final SystemSettingRepository settingsRepository;
    private final UserRepository userRepository;

    public AdminSettingsService(SystemSettingRepository settingsRepository, UserRepository userRepository) {
        this.settingsRepository = settingsRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public SystemSetting getSettings() {
        return settingsRepository.findByKey(SystemSetting.PLATFORM_KEY)
                .orElseGet(SystemSetting::createDefault);
    }

    /** Текущий лимит загрузки в МБ (для вложений и аватарки, читается при каждой загрузке). */
    @Transactional(readOnly = true)
    public int getUploadLimitMb() {
        return getSettings().getMaxUploadSizeMb();
    }

    @Transactional
    public SystemSetting updateUploadLimit(UUID adminUserId, Integer maxUploadSizeMb) {
        User admin = userRepository.findById(adminUserId)
                .orElseThrow(() -> ApiException.forbidden("admin role required"));
        if (!admin.isAdmin()) {
            throw ApiException.forbidden("admin role required");
        }
        if (maxUploadSizeMb == null || maxUploadSizeMb < 1 || maxUploadSizeMb > 4096) {
            throw ApiException.validation("maxUploadSizeMb must be between 1 and 4096");
        }
        SystemSetting setting = getSettings();
        setting.updateMaxUploadSizeMb(maxUploadSizeMb, adminUserId, Instant.now());
        return settingsRepository.save(setting);
    }

    /** #694: частичное обновление: любое из полей может быть null (не менять); оба null — 400. */
    @Transactional
    public SystemSetting update(UUID adminUserId, Integer maxUploadSizeMb, Boolean botsCreationEnabled) {
        if (maxUploadSizeMb == null && botsCreationEnabled == null) {
            throw ApiException.validation("nothing to update");
        }
        SystemSetting result = null;
        if (maxUploadSizeMb != null) result = updateUploadLimit(adminUserId, maxUploadSizeMb);
        if (botsCreationEnabled != null) {
            User admin = userRepository.findById(adminUserId)
                    .orElseThrow(() -> ApiException.forbidden("admin role required"));
            if (!admin.isAdmin()) throw ApiException.forbidden("admin role required");
            SystemSetting setting = getSettings();
            setting.updateBotsCreationEnabled(botsCreationEnabled, adminUserId, Instant.now());
            result = settingsRepository.save(setting);
        }
        return result;
    }
}
