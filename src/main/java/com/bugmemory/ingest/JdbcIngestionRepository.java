package com.bugmemory.ingest;

import com.bugmemory.ingest.GitHubModels.FixLinkCandidate;
import com.bugmemory.ingest.GitHubModels.GitHubCommitDto;
import com.bugmemory.ingest.GitHubModels.GitHubIssueDto;
import com.bugmemory.security.TenantRlsExecutor;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
@Profile("!local")
public class JdbcIngestionRepository implements IngestionRepository {

    private final JdbcTemplate jdbcTemplate;
    private final TenantRlsExecutor rlsExecutor;
    private final ObjectMapper objectMapper;

    public JdbcIngestionRepository(
            JdbcTemplate jdbcTemplate,
            TenantRlsExecutor rlsExecutor,
            ObjectMapper objectMapper
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.rlsExecutor = rlsExecutor;
        this.objectMapper = objectMapper;
    }

    @Override
    public RepoState upsertRepo(long tenantId, String owner, String name, String encryptedToken, String keyVersion) {
        String fullName = owner + "/" + name;
        return rlsExecutor.executeInTenantTransaction(tenantId, () ->
                jdbcTemplate.queryForObject("""
                        INSERT INTO repo (tenant_id, owner, name, full_name, encrypted_token, token_key_version)
                        VALUES (?, ?, ?, ?, ?, ?)
                        ON CONFLICT (tenant_id, full_name) DO UPDATE
                            SET encrypted_token = COALESCE(EXCLUDED.encrypted_token, repo.encrypted_token),
                                token_key_version = COALESCE(EXCLUDED.token_key_version, repo.token_key_version)
                        RETURNING id, tenant_id, full_name, encrypted_token, last_etag, last_synced_at
                        """,
                        (rs, rowNum) -> {
                            Timestamp ts = rs.getTimestamp("last_synced_at");
                            return new RepoState(
                                    rs.getLong("id"),
                                    rs.getLong("tenant_id"),
                                    rs.getString("full_name"),
                                    rs.getString("encrypted_token"),
                                    rs.getString("last_etag"),
                                    ts == null ? null : ts.toInstant()
                            );
                        },
                        tenantId, owner, name, fullName, encryptedToken, keyVersion
                ));
    }

    @Override
    public long createJob(long tenantId, long repoId, String status) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            Long id = jdbcTemplate.queryForObject("""
                    INSERT INTO ingestion_job (tenant_id, repo_id, status)
                    VALUES (?, ?, ?)
                    RETURNING id
                    """, Long.class, tenantId, repoId, status);
            return id == null ? 0L : id;
        });
    }

    @Override
    public void markJobRunning(long tenantId, long jobId) {
        rlsExecutor.executeInTenantTransaction(tenantId, () ->
                jdbcTemplate.update("UPDATE ingestion_job SET status = 'RUNNING', started_at = NOW() WHERE id = ?", jobId));
    }

    @Override
    public void completeJob(long tenantId, long jobId, long repoId, String etag, Instant syncedAt, int recordsProcessed) {
        rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            jdbcTemplate.update("""
                    UPDATE ingestion_job
                    SET status = 'COMPLETED',
                        finished_at = NOW(),
                        cursor_updated_at = ?,
                        records_processed = ?
                    WHERE id = ?
                    """, Timestamp.from(syncedAt), recordsProcessed, jobId);

            jdbcTemplate.update("""
                    UPDATE repo
                    SET last_etag = COALESCE(?, last_etag),
                        last_synced_at = ?
                    WHERE id = ?
                    """, etag, Timestamp.from(syncedAt), repoId);
        });
    }

    @Override
    public void failJob(long tenantId, long jobId, String errorRedacted) {
        String bounded = errorRedacted == null ? "Ingestion error" : errorRedacted;
        if (bounded.length() > 1000) {
            bounded = bounded.substring(0, 1000);
        }
        String finalMsg = bounded;
        rlsExecutor.executeInTenantTransaction(tenantId, () ->
                jdbcTemplate.update("""
                        UPDATE ingestion_job
                        SET status = 'FAILED',
                            finished_at = NOW(),
                            error_redacted = ?
                        WHERE id = ?
                        """, finalMsg, jobId));
    }

    @Override
    public long upsertBugRecord(
            long tenantId,
            long repoId,
            String sourceType,
            GitHubIssueDto issue,
            String exceptionType,
            String traceSignature
    ) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            Long id = jdbcTemplate.queryForObject("""
                    INSERT INTO bug_record (
                        tenant_id, repo_id, source_type, github_number,
                        title_redacted, body_redacted, state, exception_type, trace_signature, html_url, updated_at
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (repo_id, source_type, github_number) DO UPDATE
                        SET title_redacted = EXCLUDED.title_redacted,
                            body_redacted = EXCLUDED.body_redacted,
                            state = EXCLUDED.state,
                            exception_type = EXCLUDED.exception_type,
                            trace_signature = EXCLUDED.trace_signature,
                            html_url = EXCLUDED.html_url,
                            updated_at = EXCLUDED.updated_at
                    RETURNING id
                    """,
                    Long.class,
                    tenantId, repoId, sourceType, issue.number(),
                    issue.title(), issue.body(), issue.state(),
                    exceptionType, traceSignature, issue.htmlUrl(), toTimestamp(issue.updatedAt())
            );
            return id == null ? 0L : id;
        });
    }

    @Override
    public Set<Integer> findKnownIssueNumbers(long tenantId, long repoId) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            List<Integer> list = jdbcTemplate.queryForList("""
                    SELECT github_number FROM bug_record
                    WHERE repo_id = ? AND source_type = 'ISSUE'
                    """, Integer.class, repoId);
            return new HashSet<>(list);
        });
    }

    @Override
    public Optional<Long> findBugRecordId(long tenantId, long repoId, String sourceType, int githubNumber) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            List<Long> ids = jdbcTemplate.queryForList("""
                    SELECT id FROM bug_record
                    WHERE repo_id = ? AND source_type = ? AND github_number = ?
                    """, Long.class, repoId, sourceType, githubNumber);
            return ids.stream().findFirst();
        });
    }

    @Override
    public Optional<Long> upsertFix(
            long tenantId,
            long repoId,
            long bugRecordId,
            FixLinkCandidate link,
            GitHubCommitDto redactedCommit
    ) {
        String changedFilesJson = objectMapper.writeValueAsString(
                redactedCommit.changedFiles() == null ? List.of() : redactedCommit.changedFiles());
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            Long id = jdbcTemplate.queryForObject("""
                    INSERT INTO fix (
                        tenant_id, repo_id, bug_record_id, commit_sha, commit_url,
                        commit_message_redacted, changed_files, diff_redacted,
                        link_source, link_confidence, evidence_ref, committed_at
                    )
                    VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?)
                    ON CONFLICT (repo_id, bug_record_id, commit_sha) DO UPDATE
                        SET commit_message_redacted = EXCLUDED.commit_message_redacted,
                            changed_files = EXCLUDED.changed_files,
                            diff_redacted = EXCLUDED.diff_redacted,
                            link_confidence = GREATEST(fix.link_confidence, EXCLUDED.link_confidence),
                            committed_at = EXCLUDED.committed_at
                    RETURNING id
                    """,
                    Long.class,
                    tenantId, repoId, bugRecordId, link.commitSha(), link.commitUrl(),
                    redactedCommit.message(), changedFilesJson, redactedCommit.diff(),
                    link.linkSource().name(), link.linkConfidence(), link.evidenceRef(),
                    toTimestamp(redactedCommit.committedAt())
            );
            return Optional.ofNullable(id);
        });
    }

    @Override
    public void upsertChunk(
            long tenantId,
            long repoId,
            long bugRecordId,
            long fixId,
            int chunkIndex,
            String chunkType,
            String contentRedacted,
            float[] embedding
    ) {
        String vectorLiteral = toVectorLiteral(embedding);
        rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            jdbcTemplate.update(connection -> {
                var ps = connection.prepareStatement("""
                        INSERT INTO chunk (
                            tenant_id, repo_id, bug_record_id, fix_id,
                            chunk_index, chunk_type, content_redacted, embedding
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS vector))
                        ON CONFLICT (fix_id, chunk_index) DO UPDATE
                            SET chunk_type = EXCLUDED.chunk_type,
                                content_redacted = EXCLUDED.content_redacted,
                                embedding = COALESCE(EXCLUDED.embedding, chunk.embedding)
                        """);
                ps.setLong(1, tenantId);
                ps.setLong(2, repoId);
                ps.setLong(3, bugRecordId);
                ps.setLong(4, fixId);
                ps.setInt(5, chunkIndex);
                ps.setString(6, chunkType);
                ps.setString(7, contentRedacted);
                if (vectorLiteral == null) {
                    ps.setNull(8, Types.VARCHAR);
                } else {
                    ps.setString(8, vectorLiteral);
                }
                return ps;
            });
            return null;
        });
    }

    @Override
    public List<BugChunkTarget> findFixTargetsForChunking(long tenantId, long repoId) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () ->
                jdbcTemplate.query("""
                        SELECT br.id AS bug_record_id,
                               f.id AS fix_id,
                               br.title_redacted,
                               br.body_redacted,
                               f.commit_message_redacted,
                               f.diff_redacted
                        FROM fix f
                        JOIN bug_record br ON br.id = f.bug_record_id
                        WHERE f.repo_id = ?
                        ORDER BY f.id ASC
                        """,
                        (rs, rowNum) -> new BugChunkTarget(
                                rs.getLong("bug_record_id"),
                                rs.getLong("fix_id"),
                                rs.getString("title_redacted"),
                                rs.getString("body_redacted"),
                                rs.getString("commit_message_redacted"),
                                rs.getString("diff_redacted")
                        ),
                        repoId
                ));
    }

    @Override
    public Optional<RepoState> findRepoByFullName(long tenantId, String fullName) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            List<RepoState> rows = jdbcTemplate.query("""
                    SELECT id, tenant_id, full_name, encrypted_token, last_etag, last_synced_at
                    FROM repo
                    WHERE full_name = ?
                    """,
                    (rs, rowNum) -> {
                        Timestamp ts = rs.getTimestamp("last_synced_at");
                        return new RepoState(
                                rs.getLong("id"),
                                rs.getLong("tenant_id"),
                                rs.getString("full_name"),
                                rs.getString("encrypted_token"),
                                rs.getString("last_etag"),
                                ts == null ? null : ts.toInstant()
                        );
                    },
                    fullName
            );
            return rows.stream().findFirst();
        });
    }

    private static Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    static String toVectorLiteral(float[] embedding) {
        if (embedding == null || embedding.length == 0) {
            return null;
        }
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
