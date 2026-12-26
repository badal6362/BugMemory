package com.bugmemory.verify;

import com.bugmemory.security.TenantRlsExecutor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!local")
public class JdbcVerificationCommitLookup implements VerificationCommitLookup {

    private final JdbcTemplate jdbcTemplate;
    private final TenantRlsExecutor rlsExecutor;

    public JdbcVerificationCommitLookup(JdbcTemplate jdbcTemplate, TenantRlsExecutor rlsExecutor) {
        this.jdbcTemplate = jdbcTemplate;
        this.rlsExecutor = rlsExecutor;
    }

    @Override
    public boolean isVerifiedRepoCommit(long tenantId, long repoId, String commitUrl, String commitSha) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            Integer count = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM fix
                    WHERE tenant_id = ?
                      AND repo_id = ?
                      AND commit_sha = ?
                      AND commit_url = ?
                    """, Integer.class, tenantId, repoId, commitSha, commitUrl);
            return count != null && count > 0;
        });
    }
}
