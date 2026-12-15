package ru.spiritus.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** DTO авторизации и сессий (dto_register_request, dto_auth_response, dto_session_response). */
public final class AuthWebDtos {
    private AuthWebDtos() {}

    /** Вход регистрации: wire-пароль приходит по HTTPS; в домен попадает только как passwordHash. */
    public record RegisterRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @Size(max = 128) String displayName,
            @NotBlank @Size(min = 8, max = 72) String password,
            @Size(max = 128) String deviceName) {}

    public record LoginRequest(
            @NotBlank String username,
            @NotBlank String password,
            @Size(max = 128) String deviceName) {}

    /** accessToken (Bearer, короткий TTL); refreshToken — httpOnly cookie. */
    public record AuthResponse(
            UUID id,
            String username,
            String displayName,
            String accessToken,
            String tokenType,
            long expiresIn) {}

    /** Активная сессия устройства; refreshTokenHash наружу не отдаётся. current — сессия текущего токена (sid). */
    public record SessionResponse(
            UUID id,
            UUID userId,
            String deviceName,
            String userAgent,
            String ipAddress,
            Instant lastActivityAt,
            Instant expiresAt,
            Instant createdAt,
            boolean current) {}
}
