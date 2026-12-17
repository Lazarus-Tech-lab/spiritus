package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.PushRegistrationRepository;
import ru.spiritus.domain.PushRegistration;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** PushService: endpoint'ы UnifiedPush-дистрибьюторов (#11). Регистрация идемпотентна по (userId, endpoint), максимум 10 на пользователя. */
@Service
public class PushService {
    static final int MAX_REGISTRATIONS = 10;
    static final int MAX_ENDPOINT_LENGTH = 500;

    private final PushRegistrationRepository repository;

    public PushService(PushRegistrationRepository repository) {
        this.repository = repository;
    }

    /** endpoint — абсолютный http(s)-URL до 500 символов; существующая пара (userId, endpoint) возвращается как есть (upsert). */
    @Transactional
    public PushRegistration register(UUID userId, String endpoint, String distributor) {
        String cleaned = validateEndpoint(endpoint);
        String cleanDistributor = normalizeDistributor(distributor);
        Optional<PushRegistration> existing = repository.findByUserIdAndEndpoint(userId, cleaned);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (repository.countByUserId(userId) >= MAX_REGISTRATIONS) {
            throw ApiException.validation("maximum of " + MAX_REGISTRATIONS + " push registrations per user");
        }
        return repository.save(PushRegistration.create(userId, cleaned, cleanDistributor));
    }

    @Transactional(readOnly = true)
    public List<PushRegistration> list(UUID userId) {
        return repository.findByUserId(userId);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        repository.deleteByIdAndUserId(id, userId);
    }

    static String validateEndpoint(String endpoint) {
        String trimmed = endpoint == null ? "" : endpoint.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_ENDPOINT_LENGTH) {
            throw ApiException.validation("endpoint must be a non-blank URL of at most " + MAX_ENDPOINT_LENGTH + " characters");
        }
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException e) {
            throw ApiException.validation("endpoint must be a valid URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")) || uri.getHost() == null) {
            throw ApiException.validation("endpoint must be an absolute http(s) URL");
        }
        return trimmed;
    }

    static String normalizeDistributor(String distributor) {
        if (distributor == null) return null;
        String trimmed = distributor.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > 128) {
            throw ApiException.validation("distributor must be at most 128 characters");
        }
        return trimmed;
    }
}