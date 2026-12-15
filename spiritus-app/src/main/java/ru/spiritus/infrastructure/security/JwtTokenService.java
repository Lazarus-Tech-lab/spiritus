package ru.spiritus.infrastructure.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.TokenPort;
import ru.spiritus.domain.SystemRole;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/** Выпуск/проверка access JWT (arch_auth, порт токенов). */
@Component
public class JwtTokenService implements TokenPort {
    private final SecretKey key;
    private final long ttlSeconds;

    public JwtTokenService(
            @Value("${spiritus.security.jwt-secret}") String secret,
            @Value("${spiritus.security.access-token-ttl-seconds:900}") long ttlSeconds) {
        this.key = buildKey(secret);
        this.ttlSeconds = ttlSeconds;
    }

    @Override
    public String createAccessToken(UUID userId, String username, UUID sessionId, SystemRole role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(userId.toString())
                .claim("username", username)
                .claim("sid", sessionId == null ? null : sessionId.toString())
                .claim("role", role == null ? SystemRole.USER.name() : role.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key)
                .compact();
    }

    @Override
    public ParsedToken parseAccessToken(String token) {
        Claims claims = Jwts.parser().verifyWith(key).build()
                .parseSignedClaims(token).getPayload();
        String sid = claims.get("sid", String.class);
        String roleClaim = claims.get("role", String.class);
        SystemRole role = SystemRole.USER;
        try {
            if (roleClaim != null && !roleClaim.isBlank()) role = SystemRole.valueOf(roleClaim);
        } catch (IllegalArgumentException ignored) {
            role = SystemRole.USER;
        }
        return new ParsedToken(UUID.fromString(claims.getSubject()), claims.get("username", String.class),
                sid == null || sid.isBlank() ? null : UUID.fromString(sid), role);
    }

    @Override
    public long accessTokenTtlSeconds() { return ttlSeconds; }

    static SecretKey buildKey(String secret) {
        byte[] bytes;
        try {
            bytes = Decoders.BASE64.decode(secret);
            if (bytes.length < 32) throw new IllegalArgumentException("too short");
        } catch (RuntimeException e) {
            bytes = secret.getBytes(StandardCharsets.UTF_8);
        }
        if (bytes.length < 32) {
            throw new IllegalStateException("spiritus.security.jwt-secret must be at least 32 bytes (or base64 of 32+ bytes)");
        }
        return Keys.hmacShaKeyFor(bytes);
    }
}
