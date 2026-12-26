package com.bugmemory.web;

import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RepoCatalogRepository {

    record RepoSummary(long id, String fullName, Instant lastSyncedAt) {
    }

    record RepoCatalogItem(long id, String fullName, Instant lastSyncedAt, int bugCount) {
    }

    record BugSummary(
            long bugRecordId,
            String repositoryFullName,
            int githubNumber,
            String titleRedacted,
            String exceptionType,
            String traceSignature,
            String commitSha
    ) {
    }

    record BugDetailRecord(
            long bugRecordId,
            long repoId,
            String repositoryFullName,
            int githubNumber,
            String titleRedacted,
            String bodyRedacted,
            String exceptionType,
            String traceSignature,
            Instant fixedAt,
            String commitSha,
            String commitUrl,
            String commitMessageRedacted,
            BigDecimal linkConfidence,
            String linkSource,
            List<String> changedFiles,
            String diffRedacted
    ) {
    }

    record IngestionJobView(
            long jobId,
            String repoFullName,
            String status,
            int recordsProcessed,
            Instant cursorUpdatedAt,
            String errorRedacted
    ) {
    }

    record LinkConfidenceStatView(String source, int count, double avgConfidence) {
    }

    record AuditLogView(
            long id,
            Instant createdAt,
            String actorUsername,
            String action,
            String targetType,
            String targetId,
            String outcome
    ) {
    }

    List<RepoSummary> findAccessibleRepos(TenantPrincipal principal);

    List<RepoCatalogItem> findAccessibleRepoCatalog(TenantPrincipal principal);

    Optional<Long> findRepoIdByFullName(long tenantId, String fullName);

    List<BugSummary> findAccessibleBugSummaries(TenantPrincipal principal, int limit);

    Optional<BugDetailRecord> findAccessibleBugDetail(TenantPrincipal principal, long bugRecordId);

    List<IngestionJobView> findRecentJobs(long tenantId, int limit);

    Optional<IngestionJobView> findJobById(long tenantId, long jobId);

    List<LinkConfidenceStatView> findLinkConfidenceStats(long tenantId);

    List<AuditLogView> findRecentAuditLogs(long tenantId, int limit);
}
