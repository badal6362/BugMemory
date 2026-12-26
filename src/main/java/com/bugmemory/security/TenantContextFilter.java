package com.bugmemory.security;

import com.bugmemory.security.TenantContext.TenantPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Binds the server-authenticated tenant and user identity into {@link TenantContext}
 * for the duration of the HTTP request and guarantees cleanup afterward.
 */
public class TenantContextFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated()) {
                Object principal = auth.getPrincipal();
                if (principal instanceof AppUserDetails userDetails) {
                    TenantContext.set(new TenantPrincipal(
                            userDetails.getTenantId(),
                            userDetails.getUserId(),
                            userDetails.getUsername(),
                            userDetails.getRole()
                    ));
                } else if (!"anonymousUser".equals(principal)) {
                    boolean isAdmin = auth.getAuthorities().stream()
                            .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
                    TenantContext.set(new TenantPrincipal(
                            1L, 0L, auth.getName(), isAdmin ? "ADMIN" : "USER"));
                }
            }
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}
