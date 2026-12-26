package com.bugmemory.security;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!local")
public class JdbcAuditLogRepository implements AuditLogRepository {

    private final JdbcTemplate jdbcTemplate;
    private final TenantRlsExecutor rlsExecutor;

    public JdbcAuditLogRepository(JdbcTemplate jdbcTemplate, TenantRlsExecutor rlsExecutor) {
        this.jdbcTemplate = jdbcTemplate;
        this.rlsExecutor = rlsExecutor;
    }

    @Override
    public void insert(
            long tenantId,
            String actorUsername,
            String action,
            String targetType,
            String targetId,
            String outcome,
            String detailsRedacted
    ) {
        rlsExecutor.executeInTenantTransaction(tenantId, () -> jdbcTemplate.update("""
                INSERT INTO audit_log (tenant_id, actor_username, action, target_type, target_id, outcome, details_redacted)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                tenantId, actorUsername, action, targetType, targetId, outcome, detailsRedacted));
    }
}
