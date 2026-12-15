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
            Instant updatedAt) {}

    /** role и chatFolderId — собственные для текущего пользователя. */
    public record ChatResponse(
            UUID id,
            ChatType type,
            String title,
            boolean allowComments,
            Instant createdAt,
            Instant updatedAt,
            List<ParticipantResponse> participants,
            MessageWebDtos.MessageResponse lastMessage,
            long unreadCount,
            long mentionUnreadCount,
            String role,
            UUID chatFolderId) {}

    public record ChatPageResponse(List<ChatResponse> items, String nextCursor) {}
}
