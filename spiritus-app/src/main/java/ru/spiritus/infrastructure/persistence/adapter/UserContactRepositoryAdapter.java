package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.UserContactRepository;
import ru.spiritus.infrastructure.persistence.JpaUserContactRepository;
import ru.spiritus.infrastructure.persistence.entity.UserContactJpaEntity;

import java.util.List;
import java.util.UUID;

/** #504: адаптер контактов. #465: добавление безопасно при параллельных PUT (нарушение PK = «уже добавлен»). */
@Component
public class UserContactRepositoryAdapter implements UserContactRepository {
    private final JpaUserContactRepository jpa;
    private final UserContactInserter inserter;

    public UserContactRepositoryAdapter(JpaUserContactRepository jpa, UserContactInserter inserter) {
        this.jpa = jpa;
        this.inserter = inserter;
    }

    @Override public boolean exists(UUID ownerId, UUID contactId) { return jpa.existsById(new UserContactJpaEntity.Key(ownerId, contactId)); }
    @Override public void add(UUID ownerId, UUID contactId) {
        if (exists(ownerId, contactId)) return;
        try {
            inserter.insert(ownerId, contactId);
        } catch (DataIntegrityViolationException e) {
            // параллельный запрос добавил ту же пару раньше — результат тот же, ошибки нет
        }
    }
    @Override public void remove(UUID ownerId, UUID contactId) { jpa.deleteByPair(ownerId, contactId); }
    @Override public List<UUID> findContactIds(UUID ownerId) { return jpa.findContactIds(ownerId); }
}
