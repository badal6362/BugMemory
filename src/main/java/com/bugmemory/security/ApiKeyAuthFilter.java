package com.bugmemory.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates automation/CLI requests carrying an {@code X-API-Key} header
 * against {@code BUGMEMORY_API_KEY} using constant-time comparison.
 */
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String API_KEY_HEADER = "X-API-Key";
    private static final Logger auditLog = LoggerFactory.getLogger("SECURITY_AUDIT");

    private final String expectedApiKey;

    public ApiKeyAuthFilter(String expectedApiKey) {
        this.expectedApiKey = expectedApiKey == null ? "" : expectedApiKey.trim();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String providedKey = request.getHeader(API_KEY_HEADER);
        if (providedKey != null && !providedKey.isBlank()) {
            if (!expectedApiKey.isEmpty() && constantTimeEquals(expectedApiKey, providedKey.trim())) {
                AppUserDetails apiPrincipal = new AppUserDetails(
                        0L, 1L, "api-key-client", "", "ADMIN", true);
                var auth = new UsernamePasswordAuthenticationToken(
                        apiPrincipal, null, apiPrincipal.getAuthorities());
                SecurityContextHolder.getContext().setAuthentication(auth);
            } else {
                auditLog.warn("Rejected invalid X-API-Key on {} {} from {}",
                        request.getMethod(), request.getRequestURI(), request.getRemoteAddr());
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write("{\"error\":\"Invalid API key\"}");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8)
        );
    }
}
