package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.ReleaseNoteDeliveryRepository;
import ru.spiritus.infrastructure.persistence.JpaReleaseNoteDeliveryRepository;
import ru.spiritus.infrastructure.persistence.entity.ReleaseNoteDeliveryJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Repository
public class ReleaseNoteDeliveryRepositoryAdapter implements ReleaseNoteDeliveryRepository {
    private final JpaReleaseNoteDeliveryRepository jpa;

    public ReleaseNoteDeliveryRepositoryAdapter(JpaReleaseNoteDeliveryRepository jpa) { this.jpa = jpa; }

    @Override @Transactional(readOnly = true)
    public Set<String> deliveredVersions(UUID userId) { return new HashSet<>(jpa.versionsOf(userId)); }

    @Override @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryInsertAll(UUID userId, String platform, Collection<String> versions, Instant now) {
        try {
            for (String v : versions) {
                // save() для составного ключа делает merge (молча обновил бы существующую строку) — проверяем сами
                if (jpa.existsById(new ReleaseNoteDeliveryJpaEntity.Key(userId, platform, v))) {
                    org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                    return false;
                }
                jpa.saveAndFlush(new ReleaseNoteDeliveryJpaEntity(userId, platform, v, now));
            }
            return true;
        } catch (DataIntegrityViolationException | org.springframework.orm.ObjectOptimisticLockingFailureException e) {
            return false;
        }
    }

    @Override @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deleteAll(UUID userId, String platform, Collection<String> versions) {
        if (!versions.isEmpty()) jpa.deleteVersions(userId, platform, versions);
    }
}
