package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.ReleaseNoteDeliveryRepository;
import ru.spiritus.infrastructure.persistence.JpaReleaseNoteDeliveryRepository;
import ru.spiritus.infrastructure.persistence.JpaUserRepository;
import ru.spiritus.infrastructure.persistence.entity.ReleaseNoteDeliveryJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

@Repository
public class ReleaseNoteDeliveryRepositoryAdapter implements ReleaseNoteDeliveryRepository {
    private final JpaReleaseNoteDeliveryRepository jpa;
    private final JpaUserRepository users;

    public ReleaseNoteDeliveryRepositoryAdapter(JpaReleaseNoteDeliveryRepository jpa, JpaUserRepository users) {
        this.jpa = jpa;
        this.users = users;
    }

    @Override @Transactional(readOnly = true)
    public Set<String> deliveredVersions(UUID userId) { return new HashSet<>(jpa.versionsOf(userId)); }

    /** Блокировка строки users сериализует параллельные отчёты одного пользователя: дублей и нарушений PK нет. */
    @Override @Transactional
    public List<String> claim(UUID userId, String platform, Function<Set<String>, List<String>> selector, Instant now) {
        users.lockById(userId);
        List<String> todo = selector.apply(new HashSet<>(jpa.versionsOf(userId)));
        for (String v : todo) jpa.save(new ReleaseNoteDeliveryJpaEntity(userId, platform, v, now));
        jpa.flush();
        return todo;
    }

    @Override @Transactional
    public void deleteAll(UUID userId, String platform, Collection<String> versions) {
        if (!versions.isEmpty()) jpa.deleteVersions(userId, platform, versions);
    }
}
