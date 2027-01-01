package ru.spiritus.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import ru.spiritus.web.dto.ErrorResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;

/**
 * #714: защита {@code /internal/**} общим секретом (заголовок {@code X-Spiritus-Internal-Secret}), без JWT.
 * Нет заголовка — 401, неверный — 403; секрет в app не задан — 403 на любой запрос (fail-closed).
 */
@Component
public class InternalSecretFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Spiritus-Internal-Secret";

    private final ObjectMapper objectMapper;
    private volatile String secret;

    public InternalSecretFilter(ObjectMapper objectMapper,
                                @Value("${spiritus.bots.internal-secret:}") String secret) {
        this.objectMapper = objectMapper;
        this.secret = secret == null ? "" : secret;
    }

    // Без shouldNotFilter: область действия задаёт securityMatcher("/internal/**") цепочки в SecurityConfig
    // (по раскодированному пути). Проверка сырого getRequestURI() пропускала /%69nternal/** без секрета.
    // Авторегистрация фильтра в сервлет-контейнере отключена (SecurityConfig#internalSecretFilterRegistration).

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String expected = secret;
        String given = request.getHeader(HEADER);
        if (expected.isEmpty()) {
            reject(request, response, HttpStatus.FORBIDDEN, "err_forbidden", "internal API is not configured");
        } else if (given == null || given.isEmpty()) {
            reject(request, response, HttpStatus.UNAUTHORIZED, "err_unauthorized", "unauthorized");
        } else if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8))) {
            reject(request, response, HttpStatus.FORBIDDEN, "err_forbidden", "forbidden");
        } else {
            chain.doFilter(request, response);
        }
    }

    private void reject(HttpServletRequest req, HttpServletResponse res, HttpStatus status, String code, String message)
            throws IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(res.getOutputStream(),
                new ErrorResponse(code, message, List.of(), Instant.now(), req.getRequestURI()));
    }
}
