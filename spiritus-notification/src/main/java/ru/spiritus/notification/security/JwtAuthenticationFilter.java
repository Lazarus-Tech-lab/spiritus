package ru.spiritus.notification.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/** Access JWT: заголовок Authorization или ?access_token= для SSE. */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtVerifier jwtVerifier;
    private final SessionStatusCache sessionStatus;

    public JwtAuthenticationFilter(JwtVerifier jwtVerifier, SessionStatusCache sessionStatus) {
        this.jwtVerifier = jwtVerifier;
        this.sessionStatus = sessionStatus;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String token = resolveToken(request);
        if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                JwtVerifier.ParsedToken parsed = jwtVerifier.parse(token);
                // #252: отозванная сессия к потоку событий не подключается.
                if (!sessionStatus.isActive(parsed.sessionId())) {
                    filterChain.doFilter(request, response);
                    return;
                }
                var authentication = new UsernamePasswordAuthenticationToken(
                        new AuthenticatedUser(parsed.userId(), parsed.username(), parsed.sessionId()), null, List.of());
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (RuntimeException ex) {
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }

    private String resolveToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7).trim();
        }
        if ("/api/events/stream".equals(request.getRequestURI())) {
            String query = request.getParameter("access_token");
            if (query != null && !query.isBlank()) return query.trim();
        }
        return null;
    }
}
