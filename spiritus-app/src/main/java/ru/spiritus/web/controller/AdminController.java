package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.AdminSettingsService;
import ru.spiritus.domain.SystemSetting;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.AdminWebDtos;

/** AdminController: системные настройки платформы (только ADMIN, role-check — SecurityConfig + сервис). */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin")
@SecurityRequirement(name = "bearerAuth")
public class AdminController {
    private final AdminSettingsService settingsService;

    public AdminController(AdminSettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @GetMapping("/settings")
    @Operation(summary = "Текущие настройки (maxUploadSizeMb)")
    public AdminWebDtos.AdminSettingsResponse settings() {
        return toResponse(settingsService.getSettings());
    }

    @PutMapping("/settings")
    @Operation(summary = "Задать максимальный размер загрузки в МБ (1–100, по умолчанию 10)")
    public AdminWebDtos.AdminSettingsResponse updateSettings(@AuthenticationPrincipal AuthenticatedUser principal,
                                                             @Valid @RequestBody AdminWebDtos.UpdateAdminSettingsRequest request) {
        return toResponse(settingsService.updateUploadLimit(principal.userId(), request.maxUploadSizeMb()));
    }

    private AdminWebDtos.AdminSettingsResponse toResponse(SystemSetting setting) {
        return new AdminWebDtos.AdminSettingsResponse(
                setting.getKey(), setting.getMaxUploadSizeMb(), setting.getUpdatedBy(), setting.getUpdatedAt());
    }
}
