package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.LinkPreviewRepository;
import ru.spiritus.domain.LinkPreview;
import ru.spiritus.infrastructure.persistence.JpaLinkPreviewRepository;
import ru.spiritus.infrastructure.persistence.entity.LinkPreviewJpaEntity;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
public class LinkPreviewRepositoryAdapter implements LinkPreviewRepository {
    private final JpaLinkPreviewRepository jpa;

    public LinkPreviewRepositoryAdapter(JpaLinkPreviewRepository jpa) { this.jpa = jpa; }

    @Override
    public LinkPreview save(LinkPreview p) {
        jpa.save(new LinkPreviewJpaEntity(p.messageId(), p.url(), p.title(), p.description(), p.siteName(),
                p.imageStorageKey(), p.createdAt()));
        return p;
    }

    @Override
    public Optional<LinkPreview> findByMessageId(UUID messageId) { return jpa.findById(messageId).map(this::toDomain); }

    @Override
    public Map<UUID, LinkPreview> findByMessageIds(Collection<UUID> ids) {
        Map<UUID, LinkPreview> out = new HashMap<>();
        if (ids == null || ids.isEmpty()) return out;
        jpa.findAllById(ids).forEach(e -> out.put(e.getMessageId(), toDomain(e)));
        return out;
    }

    @Override
    public void deleteByMessageId(UUID messageId) {
        if (jpa.existsById(messageId)) jpa.deleteById(messageId);
    }

    private LinkPreview toDomain(LinkPreviewJpaEntity e) {
        return new LinkPreview(e.getMessageId(), e.getUrl(), e.getTitle(), e.getDescription(), e.getSiteName(),
                e.getImageStorageKey(), e.getCreatedAt());
    }
}
