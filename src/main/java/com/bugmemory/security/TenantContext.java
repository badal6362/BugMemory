package com.bugmemory.security;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Holds the active authenticated tenant and user context for the current
 * request or background ingestion task.
 */
public final class TenantContext {

    public record TenantPrincipal(long tenantId, long userId, String username, String role) {
    }

    private static final ThreadLocal<TenantPrincipal> HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(TenantPrincipal principal) {
        if (principal == null) {
            HOLDER.remove();
        } else {
            HOLDER.set(principal);
        }
    }

    public static Optional<TenantPrincipal> current() {
        return Optional.ofNullable(HOLDER.get());
    }

    public static long requireTenantId() {
        return current()
                .map(TenantPrincipal::tenantId)
                .orElseThrow(() -> new IllegalStateException("No tenant context bound for operation"));
    }

    public static void clear() {
        HOLDER.remove();
    }

    public static <T> T runAs(TenantPrincipal principal, Supplier<T> action) {
        TenantPrincipal previous = HOLDER.get();
        HOLDER.set(principal);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                HOLDER.remove();
            } else {
                HOLDER.set(previous);
            }
        }
    }

    public static void runAs(TenantPrincipal principal, Runnable action) {
        runAs(principal, () -> {
            action.run();
            return null;
        });
    }
}
