package com.bugmemory.web;

import com.bugmemory.security.TenantContext.TenantPrincipal;
import com.bugmemory.security.TenantRlsExecutor;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
@Profile("!local")
public class JdbcRepoCatalogRepository implements RepoCatalogRepository {

    private final JdbcTemplate jdbcTemplate;
    private final TenantRlsExecutor rlsExecutor;
    private final ObjectMapper objectMapper;

    public JdbcRepoCatalogRepository(
            JdbcTemplate jdbcTemplate,
            TenantRlsExecutor rlsExecutor,
            ObjectMapper objectMapper
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.rlsExecutor = rlsExecutor;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<RepoSummary> findAccessibleRepos(TenantPrincipal principal) {
        return findAccessibleRepoCatalog(principal).stream()
                .map(r -> new RepoSummary(r.id(), r.fullName(), r.lastSyncedAt()))
                .toList();
    }

    @Override
    public List<RepoCatalogItem> findAccessibleRepoCatalog(TenantPrincipal principal) {
        boolean admin = isAdmin(principal);
        return rlsExecutor.executeInTenantTransaction(principal.tenantId(), () ->
                jdbcTemplate.query("""
                        SELECT r.id, r.full_name, r.last_synced_at, COUNT(br.id) AS bug_count
                        FROM repo r
                        LEFT JOIN bug_record br ON br.repo_id = r.id AND br.tenant_id = r.tenant_id
                        WHERE r.tenant_id = ?
                          AND (? OR EXISTS (
                              SELECT 1 FROM user_repo_access ura
                              WHERE ura.user_id = ? AND ura.repo_id = r.id
                          ))
                        GROUP BY r.id, r.full_name, r.last_synced_at
                        ORDER BY r.full_name ASC
                        """,
                        (rs, rowNum) -> new RepoCatalogItem(
                                rs.getLong("id"),
                                rs.getString("full_name"),
                                toInstant(rs.getTimestamp("last_synced_at")),
                                rs.getInt("bug_count")
                        ),
                        principal.tenantId(), admin, principal.userId()
                ));
    }

    @Override
    public Optional<Long> findRepoIdByFullName(long tenantId, String fullName) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM repo WHERE tenant_id = ? AND full_name = ?",
                    Long.class, tenantId, fullName);
            return ids.stream().findFirst();
        });
    }

    @Override
    public List<BugSummary> findAccessibleBugSummaries(TenantPrincipal principal, int limit) {
        boolean admin = isAdmin(principal);
        return rlsExecutor.executeInTenantTransaction(principal.tenantId(), () ->
                jdbcTemplate.query("""
                        SELECT br.id, r.full_name, br.github_number, br.title_redacted,
                               br.exception_type, br.trace_signature, f.commit_sha
                        FROM bug_record br
                        JOIN repo r ON r.id = br.repo_id
                        JOIN fix f ON f.bug_record_id = br.id
                        WHERE br.tenant_id = ?
                          AND (? OR EXISTS (
                              SELECT 1 FROM user_repo_access ura
                              WHERE ura.user_id = ? AND ura.repo_id = br.repo_id
                          ))
                        ORDER BY br.id DESC
                        LIMIT ?
                        """,
                        (rs, rowNum) -> new BugSummary(
                                rs.getLong("id"),
                                rs.getString("full_name"),
                                rs.getInt("github_number"),
                                rs.getString("title_redacted"),
                                rs.getString("exception_type"),
                                rs.getString("trace_signature"),
                                rs.getString("commit_sha")
                        ),
                        principal.tenantId(), admin, principal.userId(), Math.max(1, limit)
                ));
    }

    @Override
    public Optional<BugDetailRecord> findAccessibleBugDetail(TenantPrincipal principal, long bugRecordId) {
        boolean admin = isAdmin(principal);
        return rlsExecutor.executeInTenantTransaction(principal.tenantId(), () -> {
            List<BugDetailRecord> rows = jdbcTemplate.query("""
                    SELECT br.id AS bug_record_id, br.repo_id, r.full_name, br.github_number,
                           br.title_redacted, br.body_redacted, br.exception_type, br.trace_signature,
                           f.committed_at, f.commit_sha, f.commit_url, f.commit_message_redacted,
                           f.link_confidence, f.link_source, f.changed_files::text AS changed_files_json,
                           f.diff_redacted
                    FROM bug_record br
                    JOIN repo r ON r.id = br.repo_id
                    JOIN fix f ON f.bug_record_id = br.id
                    WHERE br.tenant_id = ?
                      AND br.id = ?
                      AND (? OR EXISTS (
                          SELECT 1 FROM user_repo_access ura
                          WHERE ura.user_id = ? AND ura.repo_id = br.repo_id
                      ))
                    ORDER BY f.link_confidence DESC, f.id DESC
                    LIMIT 1
                    """,
                    (rs, rowNum) -> new BugDetailRecord(
                            rs.getLong("bug_record_id"),
                            rs.getLong("repo_id"),
                            rs.getString("full_name"),
                            rs.getInt("github_number"),
                            rs.getString("title_redacted"),
                            rs.getString("body_redacted"),
                            rs.getString("exception_type"),
                            rs.getString("trace_signature"),
                            toInstant(rs.getTimestamp("committed_at")),
                            rs.getString("commit_sha"),
                            rs.getString("commit_url"),
                            rs.getString("commit_message_redacted"),
                            rs.getBigDecimal("link_confidence"),
                            rs.getString("link_source"),
                            parseStringArray(rs.getString("changed_files_json")),
                            rs.getString("diff_redacted")
                    ),
                    principal.tenantId(), bugRecordId, admin, principal.userId()
            );
            return rows.stream().findFirst();
        });
    }

    @Override
    public List<IngestionJobView> findRecentJobs(long tenantId, int limit) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () ->
                jdbcTemplate.query("""
                        SELECT ij.id, r.full_name, ij.status, ij.records_processed, ij.cursor_updated_at, ij.error_redacted
                        FROM ingestion_job ij
                        JOIN repo r ON r.id = ij.repo_id
                        WHERE ij.tenant_id = ?
                        ORDER BY ij.id DESC
                        LIMIT ?
                        """,
                        (rs, rowNum) -> new IngestionJobView(
                                rs.getLong("id"),
                                rs.getString("full_name"),
                                rs.getString("status"),
                                rs.getInt("records_processed"),
                                toInstant(rs.getTimestamp("cursor_updated_at")),
                                rs.getString("error_redacted")
                        ),
                        tenantId, Math.max(1, limit)
                ));
    }

    @Override
    public Optional<IngestionJobView> findJobById(long tenantId, long jobId) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            List<IngestionJobView> rows = jdbcTemplate.query("""
                    SELECT ij.id, r.full_name, ij.status, ij.records_processed, ij.cursor_updated_at, ij.error_redacted
                    FROM ingestion_job ij
                    JOIN repo r ON r.id = ij.repo_id
                    WHERE ij.tenant_id = ? AND ij.id = ?
                    LIMIT 1
                    """,
                    (rs, rowNum) -> new IngestionJobView(
                            rs.getLong("id"),
                            rs.getString("full_name"),
                            rs.getString("status"),
                            rs.getInt("records_processed"),
                            toInstant(rs.getTimestamp("cursor_updated_at")),
                            rs.getString("error_redacted")
                    ),
                    tenantId, jobId
            );
            return rows.stream().findFirst();
        });
    }

    @Override
    public List<LinkConfidenceStatView> findLinkConfidenceStats(long tenantId) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () ->
                jdbcTemplate.query("""
                        SELECT link_source, COUNT(*) AS cnt, COALESCE(AVG(link_confidence), 0) AS avg_conf
                        FROM fix
                        WHERE tenant_id = ?
                        GROUP BY link_source
                        ORDER BY avg_conf DESC
                        """,
                        (rs, rowNum) -> new LinkConfidenceStatView(
                                rs.getString("link_source"),
                                rs.getInt("cnt"),
                                rs.getDouble("avg_conf")
                        ),
                        tenantId
                ));
    }

    @Override
    public List<AuditLogView> findRecentAuditLogs(long tenantId, int limit) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () ->
                jdbcTemplate.query("""
                        SELECT id, created_at, actor_username, action, target_type, target_id, outcome
                        FROM audit_log
                        WHERE tenant_id = ?
                        ORDER BY id DESC
                        LIMIT ?
                        """,
                        (rs, rowNum) -> new AuditLogView(
                                rs.getLong("id"),
                                toInstant(rs.getTimestamp("created_at")),
                                rs.getString("actor_username"),
                                rs.getString("action"),
                                rs.getString("target_type"),
                                rs.getString("target_id"),
                                rs.getString("outcome")
                        ),
                        tenantId, Math.max(1, limit)
                ));
    }

    private List<String> parseStringArray(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!node.isArray()) {
                return List.of();
            }
            List<String> files = new ArrayList<>();
            for (JsonNode elem : node) {
                files.add(elem.asString());
            }
            return files;
        } catch (Exception ex) {
            return List.of();
        }
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static boolean isAdmin(TenantPrincipal principal) {
        return "ADMIN".equalsIgnoreCase(principal.role()) || "ROLE_ADMIN".equalsIgnoreCase(principal.role());
    }
}
