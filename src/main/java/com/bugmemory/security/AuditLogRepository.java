package com.bugmemory.security;

public interface AuditLogRepository {

    void insert(
            long tenantId,
            String actorUsername,
            String action,
            String targetType,
            String targetId,
            String outcome,
            String detailsRedacted
    );
}
