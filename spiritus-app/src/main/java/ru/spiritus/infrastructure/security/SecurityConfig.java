package ru.spiritus.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import ru.spiritus.web.dto.ErrorResponse;

import java.time.Instant;
import java.util.List;

/** Авторизация (Spring Security, JWT): stateless, без токена на защищённых — 401 (err_unauthorized). */
@Configuration
public class SecurityConfig {
    public static final String[] PUBLIC_PATHS = {
            "/api/auth/register", "/api/auth/login", "/api/auth/refresh",
            "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html", "/actuator/health", "/error", "/api/public/avatars/**", "/api/features", "/api/public/contact-avatars/**",
            "/api/public/chats/*/avatar", "/api/server-cert.pem"
    };

    private final JwtAuthenticationFilter jwtFilter;
    private final InternalSecretFilter internalFilter;
    private final ObjectMapper objectMapper;

    public SecurityConfig(JwtAuthenticationFilter jwtFilter, InternalSecretFilter internalFilter, ObjectMapper objectMapper) {
        this.jwtFilter = jwtFilter;
        this.internalFilter = internalFilter;
        this.objectMapper = objectMapper;
    }

    /**
     * #714: InternalSecretFilter — @Component, и Spring Boot по умолчанию вешает его на все запросы сервлет-контейнера.
     * Отключаем: фильтр работает только внутри internalFilterChain.
     */
    @Bean
    public FilterRegistrationBean<InternalSecretFilter> internalSecretFilterRegistration(InternalSecretFilter filter) {
        FilterRegistrationBean<InternalSecretFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    /** #714: /internal/** — отдельная цепочка без JWT, доступ решает InternalSecretFilter (401/403). */
    @Bean
    @org.springframework.core.annotation.Order(1)
    public SecurityFilterChain internalFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/internal/**")
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .addFilterBefore(internalFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    @org.springframework.core.annotation.Order(2)
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> writeError(req, res, HttpStatus.UNAUTHORIZED, "err_unauthorized", "unauthorized"))
                        .accessDeniedHandler((req, res, ex) -> writeError(req, res, HttpStatus.FORBIDDEN, "err_forbidden", "forbidden")))
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private void writeError(HttpServletRequest req, jakarta.servlet.http.HttpServletResponse res,
                            HttpStatus status, String code, String message) throws java.io.IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ErrorResponse body = new ErrorResponse(code, message, List.of(), Instant.now(), req.getRequestURI());
        objectMapper.writeValue(res.getOutputStream(), body);
    }
}
