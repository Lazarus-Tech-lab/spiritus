package ru.spiritus.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ru.spiritus.domain.ChatType;
import ru.spiritus.domain.ParticipantRole;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTO чатов (dto_create_chat_request, dto_chat_response): DIRECT/GROUP/CHANNEL, роли, папки, настройки канала. */
public final class ChatWebDtos {
    private ChatWebDtos() {}

    /**
     * SELF через POST не создаётся. Для CHANNEL: participantIds — ADMIN, posterIds — POSTER, subscriberIds — SUBSCRIBER.
     */
    public record CreateChatRequest(
            @NotNull ChatType type,
            @Size(max = 255) String title,
            Boolean allowComments,
            List<UUID> participantIds,
            List<UUID> posterIds,
            List<UUID> subscriberIds) {}

    public record AddParticipantRequest(
            @NotNull UUID userId,
            ParticipantRole role) {}

    public record SetParticipantRoleRequest(@NotNull ParticipantRole role) {}

    public record ChannelSettingsRequest(@NotNull Boolean allowComments) {}

    /** #82: описание чата (пустая строка очищает; null — тоже очищение, см. ChatService). */
    public record ChatProfileRequest(@Size(max = 255) String description) {}

    /** folderId — своя папка или null (убрать чат из папки). */
    public record AssignChatFolderRequest(UUID folderId) {}

    public record ParticipantResponse(
            UUID userId,
            String username,
            String displayName,
            String avatarUrl,
            String statusText,
            boolean online,
            Instant lastSeenAt,
            Instant lastReadAt,
            String role,
            Instant joinedAt,
            Instant updatedAt,
            /** #333: настоящее имя, если я переименовал участника (иначе null). */
            String realDisplayName,
            /** #334: «Исполнитель — Трек» (null, если не играет или скрыто приватностью). */
            String nowPlaying,
            /** #690: USER | BOT | SYSTEM. */
            String kind,
            boolean isBot,
            boolean isSystem,
            /** #710: описание бота; null, если не бот или описания нет. */
            String botDescription,
            /** #752: действующие ограничения участника (null — нет). */
            ParticipantRestrictions restrictions) {}

    /** #752: что участнику запрещено в группе/канале (Bot API restrictChatMember); untilDate null — навсегда. */
    public record ParticipantRestrictions(boolean canSendMessages, boolean canSendMedia, boolean canSendPolls,
                                          boolean canSendOther, Instant untilDate) {}

    /** role и chatFolderId — собственные для текущего пользователя. */
    public record ChatResponse(
            UUID id,
            ChatType type,
            String title,
            /** #82: описание и аватарка GROUP/CHANNEL (в остальных типах null). */
            String description,
            String avatarUrl,
            boolean allowComments,
            Instant createdAt,
            Instant updatedAt,
            List<ParticipantResponse> participants,
            MessageWebDtos.MessageResponse lastMessage,
            long unreadCount,
            long mentionUnreadCount,
            String role,
            UUID chatFolderId,
            /** #7/#85: мои настройки этого чата (null mutedUntil — уведомления включены). */
            Instant mutedUntil,
            Instant pinnedAt,
            boolean notifyPreview,
            boolean notifySound,
            boolean notifyVibrate,
            /** #7: закреплённое сообщение в шапке чата (одно на чат). */
            MessageWebDtos.MessageResponse pinnedMessage,
            /** #405: фон чата от администратора (JSON клиента) и отключил ли его я. */
            String wallpaper,
            boolean wallpaperHidden,
            /** #424: группа в режиме тем (форум). */
            boolean forum) {}

    /** #85: null-поля не меняются; muted=false снимает mute, muted=true ставит до mutedUntil (null — навсегда). */
    public record ChatNotificationSettingsRequest(Boolean muted, Instant mutedUntil,
                                                  Boolean preview, Boolean sound, Boolean vibrate) {}

    public record ChatPageResponse(List<ChatResponse> items, String nextCursor) {}
}
