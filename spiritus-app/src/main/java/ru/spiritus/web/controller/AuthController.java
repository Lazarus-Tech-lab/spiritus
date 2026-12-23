package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.service.AuthService;
import ru.spiritus.domain.UserSession;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.AuthWebDtos;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth")
public class AuthController {
    public static final String REFRESH_COOKIE = "refreshToken";

    private final AuthService authService;
    private final ru.spiritus.infrastructure.security.SessionStatusCache sessionStatus;
    private final long refreshTtlDays;
    private final boolean cookieSecure;

    public AuthController(AuthService authService,
                          ru.spiritus.infrastructure.security.SessionStatusCache sessionStatus,
                          @Value("${spiritus.security.refresh-token-ttl-days:7}") long refreshTtlDays,
                          @Value("${spiritus.security.cookie-secure:false}") boolean cookieSecure) {
        this.authService = authService;
        this.sessionStatus = sessionStatus;
        this.refreshTtlDays = refreshTtlDays;
        this.cookieSecure = cookieSecure;
    }

    @PostMapping("/register")
    @Operation(summary = "Регистрация пользователя (автоматически создаётся SELF-диалог «Избранное»)")
    public ResponseEntity<AuthWebDtos.AuthResponse> register(@Valid @RequestBody AuthWebDtos.RegisterRequest request,
                                                             HttpServletRequest httpRequest) {
        var d = deviceInfo(request.deviceName(), httpRequest);
        var result = authService.register(new AuthService.RegisterCommand(
                request.username(), request.displayName(), request.password(), d.deviceName(), d.userAgent(), d.ipAddress()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, refreshCookie(result.refreshToken()))
                .body(toResponse(result));
    }

    @PostMapping("/login")
    @Operation(summary = "Вход: access JWT + refresh-token (httpOnly cookie), создаётся UserSession устройства")
    public ResponseEntity<AuthWebDtos.AuthResponse> login(@Valid @RequestBody AuthWebDtos.LoginRequest request,
                                                          HttpServletRequest httpRequest) {
        var d = deviceInfo(request.deviceName(), httpRequest);
        var result = authService.login(new AuthService.LoginCommand(
                request.username(), request.password(), d.deviceName(), d.userAgent(), d.ipAddress()));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie(result.refreshToken()))
                .body(toResponse(result));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Ротация refresh-токена, новый access JWT; обновляется lastActivityAt сессии")
    public ResponseEntity<AuthWebDtos.AuthResponse> refresh(
            @CookieValue(value = REFRESH_COOKIE, required = false) String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw ApiException.unauthorized("refresh token is missing");
        }
        var result = authService.refresh(refreshToken);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie(result.refreshToken()))
                .body(toResponse(result));
    }

    @PostMapping("/logout")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Выйти из аккаунта: отозвать текущую сессию, очистить cookie")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AuthenticatedUser principal) {
        authService.logout(principal.sessionId());
        sessionStatus.evict(principal.sessionId());
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, clearCookie())
                .build();
    }

    @PostMapping("/logout-all")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Выйти со всех устройств: отозвать все сессии пользователя")
    public ResponseEntity<Void> logoutAll(@AuthenticationPrincipal AuthenticatedUser principal) {
        authService.logoutAll(principal.userId());
        sessionStatus.clear(); // #252: все сессии пользователя — сразу
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, clearCookie())
                .build();
    }

    @GetMapping("/sessions")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Мои активные сессии (текущая помечена current)")
    public List<AuthWebDtos.SessionResponse> sessions(@AuthenticationPrincipal AuthenticatedUser principal) {
        return authService.listSessions(principal.userId()).stream()
                .map(s -> toSessionResponse(s, principal.sessionId()))
                .toList();
    }

    @DeleteMapping("/sessions/{sessionId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Завершить указанную сессию (только свою)")
    public ResponseEntity<Void> revokeSession(@AuthenticationPrincipal AuthenticatedUser principal,
                                              @PathVariable UUID sessionId) {
        authService.revokeSession(principal.userId(), sessionId);
        sessionStatus.evict(sessionId); // #252: отзыв действует сразу, без ожидания TTL кэша
        var response = ResponseEntity.noContent();
        if (sessionId.equals(principal.sessionId())) {
            response.header(HttpHeaders.SET_COOKIE, clearCookie());
        }
        return response.build();
    }

    private AuthWebDtos.SessionResponse toSessionResponse(UserSession s, UUID currentSessionId) {
        return new AuthWebDtos.SessionResponse(
                s.getId(), s.getUserId(), s.getDeviceName(), s.getUserAgent(), s.getIpAddress(),
                s.getLastActivityAt(), s.getExpiresAt(), s.getCreatedAt(),
                currentSessionId != null && currentSessionId.equals(s.getId()));
    }

    private AuthService.DeviceInfo deviceInfo(String bodyDeviceName, HttpServletRequest request) {
        String deviceName = bodyDeviceName;
        if (deviceName == null || deviceName.isBlank()) {
            deviceName = request.getHeader("X-Device-Name");
        }
        String forwardedFor = request.getHeader("X-Forwarded-For");
        String ip = forwardedFor != null && !forwardedFor.isBlank()
                ? forwardedFor.split(",")[0].trim()
                : request.getRemoteAddr();
        return new AuthService.DeviceInfo(deviceName, request.getHeader("User-Agent"), ip);
    }

    private AuthWebDtos.AuthResponse toResponse(AuthService.AuthResult result) {
        return new AuthWebDtos.AuthResponse(
                result.user().getId(), result.user().getUsername(), result.user().getDisplayName(),
                result.accessToken(), "Bearer", result.expiresInSeconds());
    }

    private String refreshCookie(String value) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/api/auth")
                .maxAge(Duration.ofDays(refreshTtlDays))
                .sameSite("Lax")
                .build()
                .toString();
    }

    private String clearCookie() {
        return ResponseCookie.from(REFRESH_COOKIE, "")
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/api/auth")
                .maxAge(0)
                .sameSite("Lax")
                .build()
                .toString();
    }
}
