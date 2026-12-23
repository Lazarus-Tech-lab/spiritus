package ru.spiritus.application.port.out;

import ru.spiritus.domain.ChatWallpaper;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** #405: фоны чатов от администраторов и отказы участников от них. */
public interface ChatWallpaperRepository {
    Optional<ChatWallpaper> find(UUID chatId);
    Map<UUID, ChatWallpaper> findByChatIds(Collection<UUID> chatIds);
    ChatWallpaper save(ChatWallpaper wallpaper);
    void delete(UUID chatId);
    /** Из [chatIds] — где [userId] отключил фон чата. */
    Set<UUID> hiddenFor(UUID userId, Collection<UUID> chatIds);
    void setHidden(UUID chatId, UUID userId, boolean hidden);
    /** Картинка [attachmentId] — фон чата, в котором состоит [userId] (доступ к файлу). */
    boolean isWallpaperOfChatWith(UUID attachmentId, UUID userId);
}
