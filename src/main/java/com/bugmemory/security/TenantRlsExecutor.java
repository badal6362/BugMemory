package com.bugmemory.security;

import com.bugmemory.config.BugMemoryProperties;
import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Executes database operations inside a transaction with PostgreSQL
 * {@code SET LOCAL app.current_tenant_id} applied so Row-Level Security
 * policies enforce tenant isolation at the database layer.
 */
@Component
@Profile("!local")
public class TenantRlsExecutor {

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final BugMemoryProperties properties;

    public TenantRlsExecutor(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            BugMemoryProperties properties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties;
    }

    public <T> T executeInTenantTransaction(long tenantId, Supplier<T> work) {
        return transactionTemplate.execute(status -> {
            if (properties.security().rlsEnabled()) {
                jdbcTemplate.queryForObject(
                        "SELECT set_config('app.current_tenant_id', ?, true)",
                        String.class,
                        String.valueOf(tenantId)
                );
            }
            return work.get();
        });
    }

    public <T> T executeForCurrentTenant(Supplier<T> work) {
        return executeInTenantTransaction(TenantContext.requireTenantId(), work);
    }

    public void executeInTenantTransaction(long tenantId, Runnable work) {
        executeInTenantTransaction(tenantId, () -> {
            work.run();
            return null;
        });
    }
}
