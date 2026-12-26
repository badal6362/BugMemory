package com.bugmemory.security;

import com.bugmemory.security.TenantContext.TenantPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Enforces per-repository authorization within the active tenant.
 */
@Service
public class RepoAuthorizationService {

    private final AppUserRepository appUserRepository;
    private final AuditLogService auditLogService;

    public RepoAuthorizationService(
            AppUserRepository appUserRepository,
            AuditLogService auditLogService
    ) {
        this.appUserRepository = appUserRepository;
        this.auditLogService = auditLogService;
    }

    public void assertCanAccessRepo(TenantPrincipal principal, long repoId) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required");
        }
        if ("ADMIN".equalsIgnoreCase(principal.role()) || "ROLE_ADMIN".equalsIgnoreCase(principal.role())) {
            return;
        }
        if (principal.userId() <= 0 || !appUserRepository.hasRepoAccess(principal.userId(), principal.tenantId(), repoId)) {
            auditLogService.record(
                    principal.tenantId(),
                    principal.username(),
                    "REPO_ACCESS_DENIED",
                    "REPO",
                    String.valueOf(repoId),
                    "DENIED",
                    "User lacks explicit repo access grant"
            );
            throw new AccessDeniedException("Repository access denied");
        }
    }
}
