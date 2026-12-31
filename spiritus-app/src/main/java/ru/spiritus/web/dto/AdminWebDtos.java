package ru.spiritus.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** DTO настроек платформы (dto_admin_settings): только ADMIN. */
public final class AdminWebDtos {
    private AdminWebDtos() {}

    public record AdminSettingsResponse(
            String key,
            Integer maxUploadSizeMb,
            UUID updatedBy,
            Instant updatedAt) {}

    /** #691: объявление от @spiritus всем пользователям; key — идемпотентность рассылки. */
    public record AnnounceRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 4096) String text,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 128) String key) {}

    public record AnnounceResponse(boolean created, long recipients) {}

    public record UpdateAdminSettingsRequest(
            @NotNull @Min(1) @Max(4096) Integer maxUploadSizeMb) {}
}
