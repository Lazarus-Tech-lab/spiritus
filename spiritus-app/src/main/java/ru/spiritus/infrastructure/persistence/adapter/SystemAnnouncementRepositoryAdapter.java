package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.SystemAnnouncementRepository;
import ru.spiritus.infrastructure.persistence.JpaSystemAnnouncementRepository;
import ru.spiritus.infrastructure.persistence.entity.SystemAnnouncementJpaEntity;

import java.time.Instant;
import java.util.UUID;

@Repository
public class SystemAnnouncementRepositoryAdapter implements SystemAnnouncementRepository {
    private final JpaSystemAnnouncementRepository jpa;

    public SystemAnnouncementRepositoryAdapter(JpaSystemAnnouncementRepository jpa) { this.jpa = jpa; }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean createIfAbsent(String key, String text, UUID createdBy) {
        if (jpa.existsById(key)) return false;
        try {
            jpa.saveAndFlush(new SystemAnnouncementJpaEntity(key, text, createdBy, Instant.now()));
            return true;
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            return false; // параллельный запрос с тем же key успел раньше
        }
    }
}
