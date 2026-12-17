package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.PushRegistrationRepository;
import ru.spiritus.domain.PushRegistration;
import ru.spiritus.infrastructure.persistence.JpaPushRegistrationRepository;
import ru.spiritus.infrastructure.persistence.entity.PushRegistrationJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PushRegistrationAdapter implements PushRegistrationRepository {
    private final JpaPushRegistrationRepository jpa;

    public PushRegistrationAdapter(JpaPushRegistrationRepository jpa) {
        this.jpa = jpa;
    }

    @Override public PushRegistration save(PushRegistration registration) {
        return toDomain(jpa.save(toEntity(registration)));
    }
    @Override public List<PushRegistration> findByUserId(UUID userId) {
        return jpa.findByUserIdOrderByCreatedAtAsc(userId).stream()
                .map(PushRegistrationAdapter::toDomain).toList();
    }
    @Override public Optional<PushRegistration> findByUserIdAndEndpoint(UUID userId, String endpoint) {
        return jpa.findByUserIdAndEndpoint(userId, endpoint).map(PushRegistrationAdapter::toDomain);
    }
    @Override public long countByUserId(UUID userId) {
        return jpa.countByUserId(userId);
    }
    @Override public void deleteByIdAndUserId(UUID id, UUID userId) {
        jpa.deleteByIdAndUserId(id, userId);
    }

    static PushRegistrationJpaEntity toEntity(PushRegistration r) {
        return new PushRegistrationJpaEntity(r.getId(), r.getUserId(), r.getEndpoint(), r.getDistributor(), r.getCreatedAt());
    }
    static PushRegistration toDomain(PushRegistrationJpaEntity e) {
        return new PushRegistration(e.getId(), e.getUserId(), e.getEndpoint(), e.getDistributor(), e.getCreatedAt());
    }
}