package ru.spiritus.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** DTO профиля и папок чатов (dto_user_response, dto_chat_folder_request/response). */
public final class UserWebDtos {
    /** #697: клиент сообщает платформу и версию (после обновления). */
    public record AppVersionRequest(@jakarta.validation.constraints.NotBlank String platform,
                                    @jakarta.validation.constraints.NotBlank String version) {}

    /** #697: настройки уведомлений (GET/PATCH). */
    /** #704: смена пароля. */
    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(min = 8, max = 72) String newPassword) {}

    public record NotificationSettings(boolean releaseNotesOptOut) {}

    /** #733: заметки «Что нового» для диалога обновления (text = null — заметок нет). */
    public record ReleaseNotesResponse(String text) {}

    private UserWebDtos() {}

    /** PATCH /api/users/me: пустая строка statusText очищает статус. */
    public record UpdateProfileRequest(
            @Size(max = 128) String displayName,
            String statusText) {}

    /** avatarUrl=/api/public/avatars/{userId} (null без аватарки); online вычисляется сервисом по Redis presence. */
    public record UserResponse(
            UUID id,
            String username,
            String displayName,
            String avatarUrl,
            String statusText,
            boolean online,
            Instant lastSeenAt,
            Instant updatedAt,
            /** #333: настоящее имя, если я переименовал этого пользователя (иначе null). */
            String realDisplayName,
            /** #504: этот пользователь в моих контактах (для себя и без зрителя — false). */
            boolean inContacts,
            /** #334: «Исполнитель — Трек», если пользователь включил и зритель видит его фото (иначе null). */
            String nowPlaying,
            /** #690: USER | BOT | SYSTEM. */
            String kind,
            boolean isBot,
            boolean isSystem,
            /** #710: описание бота (/setdescription); null у людей, SYSTEM, ботов без описания, в поиске и контактах. */
            String botDescription) {}

    /** #334: PUT /api/users/me/presence/music. */
    public record NowPlayingRequest(
            @jakarta.validation.constraints.NotNull @Size(max = 128) String artist,
            @jakarta.validation.constraints.NotBlank @Size(max = 256) String title) {}

    /** #504: PUT /api/users/{id}/contact; тело необязательно, name → также своё имя (ContactOverride). */
    public record AddContactRequest(@Size(max = 128) String name) {}

    /** #504: страница контактов. */
    public record ContactPageResponse(java.util.List<UserResponse> items, String nextCursor) {}

    /** #333: моё имя/фото для пользователя (видно только мне). */
    public record ContactOverrideResponse(java.util.UUID userId, String displayName, String avatarUrl, Instant updatedAt) {}

    public record ContactNameRequest(@Size(max = 128) String displayName) {}

    public record ChatFolderRequest(
            @NotBlank @Size(max = 64) String title,
            @Size(max = 16) String color,
            Integer sortOrder) {}

    /**
     * #332: кто видит фото профиля. visibility — EVERYBODY | NOBODY; при EVERYBODY действуют deny*, при NOBODY — allow*
     * (пользователи и участники чатов). publicPhotoUrl — публичное фото (видят те, кому основное не видно).
     */
    public record AvatarPrivacyResponse(String visibility, java.util.List<java.util.UUID> allowUserIds, java.util.List<java.util.UUID> denyUserIds,
                                        java.util.List<java.util.UUID> allowChatIds, java.util.List<java.util.UUID> denyChatIds, String publicPhotoUrl) {}

    public record AvatarPrivacyRequest(@NotBlank String visibility, java.util.List<java.util.UUID> allowUserIds, java.util.List<java.util.UUID> denyUserIds,
                                       java.util.List<java.util.UUID> allowChatIds, java.util.List<java.util.UUID> denyChatIds) {}

    /** #331: фото профиля из истории; url — /api/public/avatars/{userId}/photos/{id}. */
    public record UserPhotoResponse(java.util.UUID id, String url, java.time.Instant createdAt) {}

    /** #318: фон чата. chatId null — общий фон; spec — JSON-описание фона клиента. */
    public record ChatBackgroundResponse(java.util.UUID chatId, String spec, java.time.Instant updatedAt) {}

    /** #318: PUT /api/users/me/backgrounds/{default|chatId}. */
    public record ChatBackgroundRequest(@NotBlank @Size(max = 2000) String spec) {}

    /** POST /api/users/me/push-registrations (#11: UnifiedPush; endpoint — абсолютный http(s)-URL). */
    public record PushRegistrationRequest(
            @NotBlank @Size(max = 500) String endpoint,
            @Size(max = 128) String distributor) {}

    public record PushRegistrationResponse(
            UUID id,
            String endpoint,
            String distributor,
            Instant createdAt) {}

    public record ChatFolderResponse(
            UUID id,
            UUID userId,
            String title,
            String color,
            Integer sortOrder,
            Instant createdAt,
            Instant updatedAt,
            long chatCount) {}
}
