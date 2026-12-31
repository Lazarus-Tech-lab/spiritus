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

    private final ru.spiritus.application.service.SystemAnnounceService announceService;
    private final ru.spiritus.application.service.AdminBotService botService;

    public AdminController(AdminSettingsService settingsService,
                           ru.spiritus.application.service.SystemAnnounceService announceService,
                           ru.spiritus.application.service.AdminBotService botService) {
        this.settingsService = settingsService;
        this.announceService = announceService;
        this.botService = botService;
    }

    @GetMapping("/bots")
    @Operation(summary = "#694: список ботов (страницы): username, владелец, createdAt, revokedAt")
    public AdminWebDtos.AdminBotsPage bots(@org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
                                           @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int size) {
        var r = botService.list(page, size);
        return new AdminWebDtos.AdminBotsPage(r.items().stream().map(AdminController::toBot).toList(), r.total(),
                Math.max(page, 0), Math.min(Math.max(size, 1), 100));
    }

    @org.springframework.web.bind.annotation.PostMapping("/bots/{userId}/revoke")
    @Operation(summary = "#694: отозвать токен бота (хеш обнуляется, revokedAt)")
    public AdminWebDtos.AdminBotResponse revokeBot(@org.springframework.web.bind.annotation.PathVariable java.util.UUID userId) {
        return toBot(botService.revoke(userId));
    }

    private static AdminWebDtos.AdminBotResponse toBot(ru.spiritus.application.service.AdminBotService.BotView v) {
        return new AdminWebDtos.AdminBotResponse(v.bot().getUserId(), v.user() == null ? null : v.user().getUsername(),
                v.bot().getOwnerId(), v.owner() == null ? null : v.owner().getUsername(),
                v.bot().getCreatedAt(), v.bot().getRevokedAt());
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
        return toResponse(settingsService.update(principal.userId(), request.maxUploadSizeMb(), request.botsCreationEnabled()));
    }

    @org.springframework.web.bind.annotation.PostMapping("/announce")
    @Operation(summary = "#691: объявление от @spiritus всем пользователям; повтор с тем же key — created=false, без рассылки")
    public AdminWebDtos.AnnounceResponse announce(@AuthenticationPrincipal AuthenticatedUser principal,
                                                  @Valid @RequestBody AdminWebDtos.AnnounceRequest request) {
        var r = announceService.announce(principal.userId(), request.text(), request.key());
        return new AdminWebDtos.AnnounceResponse(r.created(), r.recipients());
    }

    private AdminWebDtos.AdminSettingsResponse toResponse(SystemSetting setting) {
        return new AdminWebDtos.AdminSettingsResponse(
                setting.getKey(), setting.getMaxUploadSizeMb(), setting.getUpdatedBy(), setting.getUpdatedAt(),
                setting.isBotsCreationEnabled());
    }
}
