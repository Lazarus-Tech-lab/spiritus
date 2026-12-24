package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.infrastructure.persistence.JpaUserContactRepository;
import ru.spiritus.infrastructure.persistence.entity.UserContactJpaEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * #465: вставка контакта в отдельной транзакции — нарушение PK при параллельном PUT откатывает только её,
 * а внешняя транзакция (profile/override/publish) не помечается rollback-only. Отдельный бин, чтобы работал прокси.
 */
@Component
public class UserContactInserter {
    private final JpaUserContactRepository jpa;

    public UserContactInserter(JpaUserContactRepository jpa) { this.jpa = jpa; }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void insert(UUID ownerId, UUID contactId) {
        jpa.saveAndFlush(new UserContactJpaEntity(ownerId, contactId, Instant.now()));
    }
}
