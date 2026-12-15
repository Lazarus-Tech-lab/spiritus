package ru.spiritus.notification.security;

import io.jsonwebtoken.Jwts;

import java.util.Date;
import java.util.UUID;

/** Генерация access JWT в тестах тем же секретом, что сконфигурирован в application.yml. */
public final class JwtVerifierTestSupport {
    private JwtVerifierTestSupport() {}

    public static String token(UUID userId, String username) {
        var key = JwtVerifier.buildKey("spiritus-dev-secret-key-for-local-development-0123456789");
        return Jwts.builder()
                .subject(userId.toString())
                .claim("username", username)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 900_000))
                .signWith(key)
                .compact();
    }
}
