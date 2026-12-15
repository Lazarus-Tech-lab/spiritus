package ru.spiritus.infrastructure.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import ru.spiritus.application.port.out.TokenPort;

import java.io.IOException;
import java.util.List;

/** Stateless-фильтр access JWT; для SSE дополнительно допускается ?access_token=. */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final TokenPort tokenPort;

    public JwtAuthenticationFilter(TokenPort tokenPort) { this.tokenPort = tokenPort; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String token = resolveToken(request);
        if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                TokenPort.ParsedToken parsed = tokenPort.parseAccessToken(token);
                AuthenticatedUser principal = new AuthenticatedUser(parsed.userId(), parsed.username(), parsed.sessionId(), parsed.role());
                var authority = new org.springframework.security.core.authority.SimpleGrantedAuthority(
                        "ROLE_" + (parsed.role() == null ? "USER" : parsed.role().name()));
                var authentication = new UsernamePasswordAuthenticationToken(principal, null, List.of(authority));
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
