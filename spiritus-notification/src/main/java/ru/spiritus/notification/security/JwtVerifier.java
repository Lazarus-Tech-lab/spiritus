package ru.spiritus.notification.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Проверка access JWT тем же секретом, что в основном приложении. */
@Component
public class JwtVerifier {
    public record ParsedToken(UUID userId, String username, UUID sessionId) {}

    private final SecretKey key;

    public JwtVerifier(@Value("${spiritus.security.jwt-secret}") String secret) {
        this.key = buildKey(secret);
    }

    public ParsedToken parse(String token) {
        Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        String sid = claims.get("sid", String.class);
        return new ParsedToken(UUID.fromString(claims.getSubject()), claims.get("username", String.class),
                sid == null || sid.isBlank() ? null : UUID.fromString(sid));
    }

    static SecretKey buildKey(String secret) {
        byte[] bytes;
        try {
            bytes = Decoders.BASE64.decode(secret);
            if (bytes.length < 32) throw new IllegalArgumentException("too short");
        } catch (RuntimeException e) {
            bytes = secret.getBytes(StandardCharsets.UTF_8);
        }
        if (bytes.length < 32) {
            throw new IllegalStateException("spiritus.security.jwt-secret must be at least 32 bytes");
        }
        return Keys.hmacShaKeyFor(bytes);
    }
}
