package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.PrivacyExceptionRepository;
import ru.spiritus.domain.PrivacyException;
import ru.spiritus.infrastructure.persistence.JpaPrivacyExceptionRepository;
import ru.spiritus.infrastructure.persistence.entity.PrivacyExceptionJpaEntity;

import java.util.List;
import java.util.UUID;

/** #332: адаптер исключений приватности. */
@Component
public class PrivacyExceptionRepositoryAdapter implements PrivacyExceptionRepository {
    private final JpaPrivacyExceptionRepository jpa;

    public PrivacyExceptionRepositoryAdapter(JpaPrivacyExceptionRepository jpa) { this.jpa = jpa; }

    @Override public List<PrivacyException> findByOwner(UUID ownerId, String setting) {
        return jpa.findByOwnerIdAndSetting(ownerId, setting).stream()
                .map(e -> new PrivacyException(e.getId(), e.getOwnerId(), e.getSetting(), e.getMode(), e.getTargetUserId(), e.getTargetChatId(), e.getCreatedAt()))
                .toList();
    }

    @Override @Transactional
    public void replaceAll(UUID ownerId, String setting, List<PrivacyException> exceptions) {
        jpa.deleteByOwnerAndSetting(ownerId, setting);
        jpa.flush();
        jpa.saveAll(exceptions.stream().map(x -> new PrivacyExceptionJpaEntity(x.id(), x.ownerId(), x.setting(), x.mode(),
                x.targetUserId(), x.targetChatId(), x.createdAt())).toList());
    }
}
