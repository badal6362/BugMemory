package com.bugmemory.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Per-IP fixed-window rate limiter protecting search, ingestion, feedback,
 * and evaluation endpoints from abuse.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger auditLog = LoggerFactory.getLogger("SECURITY_AUDIT");

    private record WindowCounter(long minuteBucket, AtomicInteger count) {
    }

    private final int maxRequestsPerMinute;
    private final Clock clock;
    private final Map<String, WindowCounter> counters = new ConcurrentHashMap<>();

    public RateLimitFilter(int maxRequestsPerMinute) {
        this(maxRequestsPerMinute, Clock.systemUTC());
    }

    RateLimitFilter(int maxRequestsPerMinute, Clock clock) {
        this.maxRequestsPerMinute = maxRequestsPerMinute;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/css/")
                || path.startsWith("/js/")
                || path.startsWith("/app/assets/")
                || "/login".equals(path);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (maxRequestsPerMinute <= 0) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientKey = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        long currentMinute = clock.instant().getEpochSecond() / 60L;

        WindowCounter counter = counters.compute(clientKey, (k, existing) -> {
            if (existing == null || existing.minuteBucket() != currentMinute) {
                return new WindowCounter(currentMinute, new AtomicInteger(1));
            }
            existing.count().incrementAndGet();
            return existing;
        });

        if (counters.size() > 1000) {
            counters.entrySet().removeIf(e -> e.getValue().minuteBucket() < currentMinute);
        }

        if (counter.count().get() > maxRequestsPerMinute) {
            auditLog.warn("Rate limit exceeded for {} on {} {}",
                    clientKey, request.getMethod(), request.getRequestURI());
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"Rate limit exceeded. Try again shortly.\"}");
            return;
        }

        filterChain.doFilter(request, response);
    }
}
