package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.SystemSettingRepository;
import ru.spiritus.domain.SystemSetting;
import ru.spiritus.infrastructure.persistence.JpaSystemSettingRepository;
import ru.spiritus.infrastructure.persistence.entity.SystemSettingJpaEntity;

import java.util.Optional;

@Repository
public class SystemSettingRepositoryAdapter implements SystemSettingRepository {
    private final JpaSystemSettingRepository jpa;

    public SystemSettingRepositoryAdapter(JpaSystemSettingRepository jpa) { this.jpa = jpa; }

    @Override public Optional<SystemSetting> findByKey(String key) {
        return jpa.findByKey(key).map(SystemSettingRepositoryAdapter::toDomain);
    }
    @Override public SystemSetting save(SystemSetting setting) {
        return toDomain(jpa.save(toEntity(setting)));
    }

    static SystemSettingJpaEntity toEntity(SystemSetting s) {
        return new SystemSettingJpaEntity(s.getId(), s.getKey(), s.getMaxUploadSizeMb(), s.getUpdatedBy(), s.getUpdatedAt())
                .withBotsCreationEnabled(s.isBotsCreationEnabled());
    }
    static SystemSetting toDomain(SystemSettingJpaEntity e) {
        return new SystemSetting(e.getId(), e.getKey(), e.getMaxUploadSizeMb(), e.getUpdatedBy(), e.getUpdatedAt())
                .withBotsCreationEnabled(e.isBotsCreationEnabled());
    }
}
