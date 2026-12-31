package ru.spiritus.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.time.Instant;
import java.util.UUID;

/** DTO настроек платформы (dto_admin_settings): только ADMIN. */
public final class AdminWebDtos {
    private AdminWebDtos() {}

    public record AdminSettingsResponse(
            String key,
            Integer maxUploadSizeMb,
            UUID updatedBy,
            Instant updatedAt,
            boolean botsCreationEnabled) {}

    /** #694: бот в админском списке. */
    public record AdminBotResponse(UUID userId, String username, UUID ownerId, String ownerUsername,
                                   Instant createdAt, Instant revokedAt) {}

    public record AdminBotsPage(java.util.List<AdminBotResponse> items, long total, int page, int size) {}

    /** #691: объявление от @spiritus всем пользователям; key — идемпотентность рассылки. */
    public record AnnounceRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 4096) String text,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 128) String key) {}

    public record AnnounceResponse(boolean created, long recipients) {}

    public record UpdateAdminSettingsRequest(
            @Min(1) @Max(4096) Integer maxUploadSizeMb,
            Boolean botsCreationEnabled) {}
}
