package com.bugmemory.security;

import java.time.LocalDate;
import java.util.Optional;

public interface AppUserRepository {

    record AppUserRecord(
            long id,
            long tenantId,
            String username,
            String passwordHash,
            String role,
            int dailyTokenLimit,
            int tokensUsedToday,
            LocalDate quotaResetDate,
            boolean enabled
    ) {
    }

    Optional<AppUserRecord> findByUsername(String username);

    default Optional<AppUserRecord> createUser(long tenantId, String username, String passwordHash, String role) {
        return Optional.empty();
    }

    boolean hasRepoAccess(long userId, long tenantId, long repoId);

    boolean tryConsumeTokens(long userId, int estimatedTokens);
}
