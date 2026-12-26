package com.bugmemory.eval;

import com.bugmemory.eval.EvaluationModels.IndexedFixedBug;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import com.bugmemory.security.TenantRlsExecutor;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!local")
public class JdbcEvaluationRepository implements EvaluationRepository {

    private final JdbcTemplate jdbcTemplate;
    private final TenantRlsExecutor rlsExecutor;

    public JdbcEvaluationRepository(JdbcTemplate jdbcTemplate, TenantRlsExecutor rlsExecutor) {
        this.jdbcTemplate = jdbcTemplate;
        this.rlsExecutor = rlsExecutor;
    }

    @Override
    public List<IndexedFixedBug> findEvaluatableFixedBugs(TenantPrincipal principal, String repositoryFullName) {
        String repoFilter = (repositoryFullName == null || repositoryFullName.isBlank())
                ? null : repositoryFullName.trim();
        boolean admin = "ADMIN".equalsIgnoreCase(principal.role())
                || "ROLE_ADMIN".equalsIgnoreCase(principal.role());

        return rlsExecutor.executeInTenantTransaction(principal.tenantId(), () ->
                jdbcTemplate.query("""
                        SELECT br.id AS bug_record_id, br.repo_id, r.full_name,
                               br.trace_signature, br.exception_type,
                               br.title_redacted, br.body_redacted, f.commit_sha
                        FROM bug_record br
                        JOIN repo r ON r.id = br.repo_id
                        JOIN fix f ON f.bug_record_id = br.id
                        WHERE br.tenant_id = ?
                          AND br.trace_signature IS NOT NULL
                          AND br.trace_signature <> ''
                          AND (CAST(? AS VARCHAR) IS NULL OR r.full_name = ?)
                          AND (? OR EXISTS (
                              SELECT 1 FROM user_repo_access ura
                              WHERE ura.user_id = ? AND ura.repo_id = br.repo_id
                          ))
                        ORDER BY br.id ASC
                        """,
                        (rs, rowNum) -> new IndexedFixedBug(
                                rs.getLong("bug_record_id"),
                                rs.getLong("repo_id"),
                                rs.getString("full_name"),
                                rs.getString("trace_signature"),
                                rs.getString("exception_type"),
                                rs.getString("title_redacted"),
                                rs.getString("body_redacted"),
                                rs.getString("commit_sha")
                        ),
                        principal.tenantId(),
                        repoFilter, repoFilter,
                        admin, principal.userId()
                ));
    }
}
