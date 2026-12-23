package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.ChatWallpaperRepository;
import ru.spiritus.domain.ChatWallpaper;
import ru.spiritus.infrastructure.persistence.JpaChatWallpaperOptOutRepository;
import ru.spiritus.infrastructure.persistence.JpaChatWallpaperRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatWallpaperJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.ChatWallpaperOptOutJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** #405 */
@Component
public class ChatWallpaperRepositoryAdapter implements ChatWallpaperRepository {
    private final JpaChatWallpaperRepository wallpapers;
    private final JpaChatWallpaperOptOutRepository optOuts;

    public ChatWallpaperRepositoryAdapter(JpaChatWallpaperRepository wallpapers, JpaChatWallpaperOptOutRepository optOuts) {
        this.wallpapers = wallpapers;
        this.optOuts = optOuts;
    }

    @Override public Optional<ChatWallpaper> find(UUID chatId) {
        return wallpapers.findById(chatId).map(ChatWallpaperRepositoryAdapter::toDomain);
    }

    @Override public Map<UUID, ChatWallpaper> findByChatIds(Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return Map.of();
        return wallpapers.findAllById(chatIds).stream().map(ChatWallpaperRepositoryAdapter::toDomain)
                .collect(Collectors.toMap(ChatWallpaper::chatId, w -> w));
    }

    @Override public ChatWallpaper save(ChatWallpaper w) {
        return toDomain(wallpapers.save(new ChatWallpaperJpaEntity(w.chatId(), w.spec(), w.attachmentId(), w.updatedBy(), w.updatedAt())));
    }

    @Override public void delete(UUID chatId) {
        if (wallpapers.existsById(chatId)) wallpapers.deleteById(chatId);
    }

    @Override public Set<UUID> hiddenFor(UUID userId, Collection<UUID> chatIds) {
        if (userId == null || chatIds == null || chatIds.isEmpty()) return Set.of();
        return new HashSet<>(optOuts.hiddenChatIds(userId, chatIds));
    }

    @Override public void setHidden(UUID chatId, UUID userId, boolean hidden) {
        var key = new ChatWallpaperOptOutJpaEntity.Key(chatId, userId);
        if (hidden && !optOuts.existsById(key)) optOuts.save(new ChatWallpaperOptOutJpaEntity(chatId, userId, Instant.now()));
        if (!hidden && optOuts.existsById(key)) optOuts.deleteById(key);
    }

    @Override public boolean isWallpaperOfChatWith(UUID attachmentId, UUID userId) {
        return attachmentId != null && userId != null && wallpapers.isWallpaperOfChatWith(attachmentId, userId);
    }

    private static ChatWallpaper toDomain(ChatWallpaperJpaEntity e) {
        return new ChatWallpaper(e.getChatId(), e.getSpec(), e.getAttachmentId(), e.getUpdatedBy(), e.getUpdatedAt());
    }
}
