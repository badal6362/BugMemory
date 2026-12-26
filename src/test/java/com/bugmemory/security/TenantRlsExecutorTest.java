package com.bugmemory.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.config.BugMemoryProperties.AiProperties;
import com.bugmemory.config.BugMemoryProperties.GitHubProperties;
import com.bugmemory.config.BugMemoryProperties.SearchProperties;
import com.bugmemory.config.BugMemoryProperties.SecurityProperties;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

class TenantRlsExecutorTest {

    @Test
    void setsTransactionLocalTenantIdAndRestoresTenantContext() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        TransactionTemplate txTemplate = mock(TransactionTemplate.class);
        when(txTemplate.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });

        BugMemoryProperties props = new BugMemoryProperties(
                new GitHubProperties("https://api.github.com", List.of("api.github.com"), "", "", 10, 16000, 12000),
                new SearchProperties(3, 60, 0.012, 1.4, 1.0, 1.0, 0.008),
                new AiProperties(50000, 3500, 500, 1536),
                new SecurityProperties("", "admin", "", "", 60, 32768, true)
        );

        TenantRlsExecutor executor = new TenantRlsExecutor(jdbcTemplate, txTemplate, props);

        String result = TenantContext.runAs(new TenantPrincipal(42L, 9L, "bob", "USER"), () ->
                executor.executeForCurrentTenant(() -> "ok"));

        assertThat(result).isEqualTo("ok");
        assertThat(TenantContext.current()).isEmpty();
        verify(jdbcTemplate).queryForObject(
                "SELECT set_config('app.current_tenant_id', ?, true)",
                String.class,
                "42"
        );

        assertThatThrownBy(TenantContext::requireTenantId)
                .isInstanceOf(IllegalStateException.class);
    }
}
