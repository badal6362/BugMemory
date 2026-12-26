package com.bugmemory.feedback;

import com.bugmemory.security.TenantRlsExecutor;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!local")
public class JdbcFeedbackRepository implements FeedbackRepository {

    private final JdbcTemplate jdbcTemplate;
    private final TenantRlsExecutor rlsExecutor;

    public JdbcFeedbackRepository(JdbcTemplate jdbcTemplate, TenantRlsExecutor rlsExecutor) {
        this.jdbcTemplate = jdbcTemplate;
        this.rlsExecutor = rlsExecutor;
    }

    @Override
    public Optional<Long> findRepoIdForBugRecord(long tenantId, long bugRecordId) {
        return rlsExecutor.executeInTenantTransaction(tenantId, () -> {
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT repo_id FROM bug_record WHERE tenant_id = ? AND id = ?",
                    Long.class, tenantId, bugRecordId);
            return ids.stream().findFirst();
        });
    }

    @Override
    public void insertFeedback(
            long tenantId,
            long repoId,
            Long userId,
            long bugRecordId,
            String queryFingerprint,
            boolean helpful
    ) {
        rlsExecutor.executeInTenantTransaction(tenantId, () ->
                jdbcTemplate.update("""
                        INSERT INTO feedback (tenant_id, repo_id, user_id, bug_record_id, query_fingerprint, helpful)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                        tenantId,
                        repoId,
                        (userId != null && userId > 0) ? userId : null,
                        bugRecordId,
                        queryFingerprint,
                        helpful
                ));
    }
}
