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

    public record UpdateAdminSettingsRequest(
            @NotNull @Min(1) @Max(4096) Integer maxUploadSizeMb) {}
}
