package com.bugmemory.search;

import com.bugmemory.search.SearchModels.BugCandidateRow;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import com.bugmemory.security.TenantRlsExecutor;
import java.sql.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * PostgreSQL + pgvector + RLS implementation of {@link SearchStore}.
 */
@Repository
@Profile("!local")
public class JdbcSearchStore implements SearchStore {

    private final JdbcTemplate jdbcTemplate;
    private final TenantRlsExecutor rlsExecutor;
    private final ObjectMapper objectMapper;

    public JdbcSearchStore(
            JdbcTemplate jdbcTemplate,
            TenantRlsExecutor rlsExecutor,
            ObjectMapper objectMapper
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.rlsExecutor = rlsExecutor;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<BugCandidateRow> findBySignature(
            TenantPrincipal principal,
            String repositoryFullName,
            String traceSignature,
            String exceptionType,
            int limit,
            Long excludeBugRecordId,
            String excludeCommitSha
    ) {
        if ((traceSignature == null || traceSignature.isBlank())
                && (exceptionType == null || exceptionType.isBlank())) {
            return List.of();
        }
        String repoFilter = emptyToNull(repositoryFullName);
        String sig = emptyToNull(traceSignature);
        String ex = emptyToNull(exceptionType);
        String exclSha = emptyToNull(excludeCommitSha);
        boolean admin = isAdmin(principal);

        return rlsExecutor.executeInTenantTransaction(principal.tenantId(), () ->
                jdbcTemplate.query("""
                        SELECT br.id AS bug_record_id, br.repo_id, r.full_name, br.github_number,
                               br.title_redacted, br.body_redacted, br.exception_type, br.trace_signature,
                               f.id AS fix_id, f.commit_sha, f.commit_url, f.commit_message_redacted,
                               f.changed_files::text AS changed_files_json, f.diff_redacted,
                               f.link_confidence, f.committed_at,
                               COALESCE(c.id, 0) AS chunk_id, COALESCE(c.chunk_type, 'BUG_REPORT') AS chunk_type,
                               COALESCE(c.content_redacted, '') AS chunk_content,
                               CASE
                                   WHEN CAST(? AS VARCHAR) IS NOT NULL AND br.trace_signature = ? THEN 1.0
                                   WHEN CAST(? AS VARCHAR) IS NOT NULL AND br.exception_type = ? THEN 0.5
                                   ELSE 0.0
                               END AS signal_score
                        FROM bug_record br
                        JOIN repo r ON r.id = br.repo_id
                        JOIN fix f ON f.bug_record_id = br.id
                        LEFT JOIN LATERAL (
                            SELECT id, chunk_type, content_redacted
                            FROM chunk
                            WHERE fix_id = f.id
                            ORDER BY chunk_index ASC
                            LIMIT 1
                        ) c ON TRUE
                        WHERE br.tenant_id = ?
                          AND (CAST(? AS VARCHAR) IS NULL OR r.full_name = ?)
                          AND (? OR EXISTS (
                              SELECT 1 FROM user_repo_access ura
                              WHERE ura.user_id = ? AND ura.repo_id = br.repo_id
                          ))
                          AND (CAST(? AS BIGINT) IS NULL OR br.id <> ?)
                          AND (CAST(? AS VARCHAR) IS NULL OR f.commit_sha <> ?)
                          AND ((CAST(? AS VARCHAR) IS NOT NULL AND br.trace_signature = ?) OR (CAST(? AS VARCHAR) IS NOT NULL AND br.exception_type = ?))
                        ORDER BY signal_score DESC, f.link_confidence DESC, br.id DESC
                        LIMIT ?
                        """,
                        (rs, rowNum) -> mapRow(rs),
                        sig, sig, ex, ex,
                        principal.tenantId(),
                        repoFilter, repoFilter,
                        admin, principal.userId(),
                        excludeBugRecordId, excludeBugRecordId,
                        exclSha, exclSha,
                        sig, sig, ex, ex,
                        limit
                ));
    }

    @Override
    public List<BugCandidateRow> findByKeyword(
            TenantPrincipal principal,
            String repositoryFullName,
            String orTsQuery,
            int limit,
            Long excludeBugRecordId,
            String excludeCommitSha
    ) {
        if (orTsQuery == null || orTsQuery.isBlank()) {
            return List.of();
        }
        String repoFilter = emptyToNull(repositoryFullName);
        String exclSha = emptyToNull(excludeCommitSha);
        boolean admin = isAdmin(principal);

        return rlsExecutor.executeInTenantTransaction(principal.tenantId(), () ->
                jdbcTemplate.query("""
                        SELECT br.id AS bug_record_id, br.repo_id, r.full_name, br.github_number,
                               br.title_redacted, br.body_redacted, br.exception_type, br.trace_signature,
                               f.id AS fix_id, f.commit_sha, f.commit_url, f.commit_message_redacted,
                               f.changed_files::text AS changed_files_json, f.diff_redacted,
                               f.link_confidence, f.committed_at,
                               c.id AS chunk_id, c.chunk_type, c.content_redacted AS chunk_content,
                               ts_rank_cd(c.content_tsv, to_tsquery('english', ?)) AS signal_score
                        FROM chunk c
                        JOIN bug_record br ON br.id = c.bug_record_id
                        JOIN repo r ON r.id = c.repo_id
                        JOIN fix f ON f.id = c.fix_id
                        WHERE c.tenant_id = ?
                          AND (CAST(? AS VARCHAR) IS NULL OR r.full_name = ?)
                          AND (? OR EXISTS (
                              SELECT 1 FROM user_repo_access ura
                              WHERE ura.user_id = ? AND ura.repo_id = c.repo_id
                          ))
                          AND (CAST(? AS BIGINT) IS NULL OR br.id <> ?)
                          AND (CAST(? AS VARCHAR) IS NULL OR f.commit_sha <> ?)
                          AND c.content_tsv @@ to_tsquery('english', ?)
                        ORDER BY signal_score DESC, f.link_confidence DESC
                        LIMIT ?
                        """,
                        (rs, rowNum) -> mapRow(rs),
                        orTsQuery,
                        principal.tenantId(),
                        repoFilter, repoFilter,
                        admin, principal.userId(),
                        excludeBugRecordId, excludeBugRecordId,
                        exclSha, exclSha,
                        orTsQuery,
                        limit
                ));
    }

    @Override
    public List<BugCandidateRow> findByVector(
            TenantPrincipal principal,
            String repositoryFullName,
            float[] queryEmbedding,
            int limit,
            Long excludeBugRecordId,
            String excludeCommitSha
    ) {
        if (queryEmbedding == null || queryEmbedding.length == 0) {
            return List.of();
        }
        String vectorLiteral = toVectorLiteral(queryEmbedding);
        String repoFilter = emptyToNull(repositoryFullName);
        String exclSha = emptyToNull(excludeCommitSha);
        boolean admin = isAdmin(principal);

        return rlsExecutor.executeInTenantTransaction(principal.tenantId(), () ->
                jdbcTemplate.query("""
                        SELECT br.id AS bug_record_id, br.repo_id, r.full_name, br.github_number,
                               br.title_redacted, br.body_redacted, br.exception_type, br.trace_signature,
                               f.id AS fix_id, f.commit_sha, f.commit_url, f.commit_message_redacted,
                               f.changed_files::text AS changed_files_json, f.diff_redacted,
                               f.link_confidence, f.committed_at,
                               c.id AS chunk_id, c.chunk_type, c.content_redacted AS chunk_content,
                               GREATEST(0.0, 1.0 - (c.embedding <=> CAST(? AS vector))) AS signal_score
                        FROM chunk c
                        JOIN bug_record br ON br.id = c.bug_record_id
                        JOIN repo r ON r.id = c.repo_id
                        JOIN fix f ON f.id = c.fix_id
                        WHERE c.tenant_id = ?
                          AND c.embedding IS NOT NULL
                          AND (CAST(? AS VARCHAR) IS NULL OR r.full_name = ?)
                          AND (? OR EXISTS (
                              SELECT 1 FROM user_repo_access ura
                              WHERE ura.user_id = ? AND ura.repo_id = c.repo_id
                          ))
                          AND (CAST(? AS BIGINT) IS NULL OR br.id <> ?)
                          AND (CAST(? AS VARCHAR) IS NULL OR f.commit_sha <> ?)
                        ORDER BY c.embedding <=> CAST(? AS vector) ASC
                        LIMIT ?
                        """,
                        (rs, rowNum) -> mapRow(rs),
                        vectorLiteral,
                        principal.tenantId(),
                        repoFilter, repoFilter,
                        admin, principal.userId(),
                        excludeBugRecordId, excludeBugRecordId,
                        exclSha, exclSha,
                        vectorLiteral,
                        limit
                ));
    }

    @Override
    public List<RetrievedChunk> findChunksForBugRecord(long tenantId, long bugRecordId) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () ->
                jdbcTemplate.query("""
                        SELECT id, chunk_type, content_redacted
                        FROM chunk
                        WHERE tenant_id = ? AND bug_record_id = ?
                        ORDER BY chunk_index ASC
                        """,
                        (rs, rowNum) -> new RetrievedChunk(
                                rs.getLong("id"),
                                rs.getString("chunk_type"),
                                rs.getString("content_redacted")
                        ),
                        tenantId, bugRecordId
                ));
    }

    @Override
    public Map<Long, long[]> findFeedbackCounts(long tenantId, List<Long> bugRecordIds) {
        if (bugRecordIds == null || bugRecordIds.isEmpty()) {
            return Map.of();
        }
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            Map<Long, long[]> counts = new LinkedHashMap<>();
            jdbcTemplate.query(connection -> {
                var ps = connection.prepareStatement("""
                        SELECT bug_record_id,
                               SUM(CASE WHEN helpful THEN 1 ELSE 0 END) AS helpful_cnt,
                               SUM(CASE WHEN NOT helpful THEN 1 ELSE 0 END) AS not_helpful_cnt
                        FROM feedback
                        WHERE tenant_id = ? AND bug_record_id = ANY(?)
                        GROUP BY bug_record_id
                        """);
                ps.setLong(1, tenantId);
                Array arr = connection.createArrayOf("bigint", bugRecordIds.toArray(Long[]::new));
                ps.setArray(2, arr);
                return ps;
            }, rs -> {
                counts.put(rs.getLong("bug_record_id"),
                        new long[]{rs.getLong("helpful_cnt"), rs.getLong("not_helpful_cnt")});
            });
            return counts;
        });
    }

    @Override
    public int countNewerCommitsTouchingFiles(
            long tenantId,
            long repoId,
            Instant committedAt,
            List<String> changedFiles
    ) {
        if (committedAt == null || changedFiles == null || changedFiles.isEmpty()) {
            return 0;
        }
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            Integer count = jdbcTemplate.query(connection -> {
                var ps = connection.prepareStatement("""
                        SELECT COUNT(DISTINCT commit_sha)
                        FROM fix
                        WHERE tenant_id = ?
                          AND repo_id = ?
                          AND committed_at > ?
                          AND changed_files ?| ?
                        """);
                ps.setLong(1, tenantId);
                ps.setLong(2, repoId);
                ps.setTimestamp(3, Timestamp.from(committedAt));
                ps.setArray(4, connection.createArrayOf("text", changedFiles.toArray(String[]::new)));
                return ps;
            }, rs -> rs.next() ? rs.getInt(1) : 0);
            return count == null ? 0 : count;
        });
    }

    private BugCandidateRow mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp ts = rs.getTimestamp("committed_at");
        return new BugCandidateRow(
                rs.getLong("bug_record_id"),
                rs.getLong("repo_id"),
                rs.getString("full_name"),
                rs.getInt("github_number"),
                rs.getString("title_redacted"),
                rs.getString("body_redacted"),
                rs.getString("exception_type"),
                rs.getString("trace_signature"),
                rs.getLong("fix_id"),
                rs.getString("commit_sha"),
                rs.getString("commit_url"),
                rs.getString("commit_message_redacted"),
                parseJsonArray(rs.getString("changed_files_json")),
                rs.getString("diff_redacted"),
                rs.getBigDecimal("link_confidence"),
                ts == null ? null : ts.toInstant(),
                rs.getLong("chunk_id"),
                rs.getString("chunk_type"),
                rs.getString("chunk_content"),
                rs.getDouble("signal_score")
        );
    }

    private List<String> parseJsonArray(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!node.isArray()) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (JsonNode item : node) {
                out.add(item.asString(""));
            }
            return out;
        } catch (Exception ex) {
            return List.of();
        }
    }

    private static boolean isAdmin(TenantPrincipal principal) {
        return "ADMIN".equalsIgnoreCase(principal.role()) || "ROLE_ADMIN".equalsIgnoreCase(principal.role());
    }

    private static String emptyToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private static String toVectorLiteral(float[] embedding) {
        StringBuilder sb = new StringBuilder(embedding.length * 8 + 2);
        sb.append('[');
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(embedding[i]);
        }
        sb.append(']');
        return sb.toString();
    }
}
