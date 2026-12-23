package ru.spiritus.infrastructure.persistence.adapter;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.RetentionPort;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** #313: массовые DELETE служебных таблиц (одним запросом, без загрузки строк). */
@Component
public class RetentionAdapter implements RetentionPort {
    private final EntityManager em;

    public RetentionAdapter(EntityManager em) {
        this.em = em;
    }

    @Override @Transactional
    public int deleteSendDedupBefore(Instant before) {
        return em.createQuery("delete from MessageSendDedupJpaEntity d where d.createdAt < :before")
                .setParameter("before", before).executeUpdate();
    }

    @Override @Transactional
    public int deleteDeadSessionsBefore(Instant before) {
        return em.createQuery("delete from UserSessionJpaEntity s where s.expiresAt < :before or s.revokedAt < :before")
                .setParameter("before", before).executeUpdate();
    }

    @Override @Transactional(readOnly = true)
    public List<StaleUpload> findStaleUploads(Instant before, int limit) {
        List<Object[]> rows = em.createQuery("select u.id, u.tempFile from UploadSessionJpaEntity u where u.updatedAt < :before order by u.updatedAt", Object[].class)
                .setParameter("before", before).setMaxResults(limit).getResultList();
        return rows.stream().map(r -> new StaleUpload((UUID) r[0], (String) r[1])).toList();
    }

    @Override @Transactional
    public void deleteUploads(List<UUID> ids) {
        if (ids.isEmpty()) return;
        em.createQuery("delete from UploadSessionJpaEntity u where u.id in :ids").setParameter("ids", ids).executeUpdate();
    }
}
