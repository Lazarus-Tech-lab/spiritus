package ru.spiritus.application.port.out;

import ru.spiritus.domain.LinkPreview;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Порт: превью ссылок сообщений (#19). */
public interface LinkPreviewRepository {
    LinkPreview save(LinkPreview preview);
    Optional<LinkPreview> findByMessageId(UUID messageId);
    Map<UUID, LinkPreview> findByMessageIds(Collection<UUID> messageIds);
    void deleteByMessageId(UUID messageId);
}
