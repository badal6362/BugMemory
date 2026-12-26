package com.bugmemory.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.bugmemory.eval.EvaluationModels.EvaluationReport;
import com.bugmemory.eval.RetrievalEvaluationService;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.HybridSearchService;
import com.bugmemory.search.SearchModels.SearchRequest;
import com.bugmemory.search.SearchModels.SearchResponse;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * Full PostgreSQL + pgvector Testcontainers integration suite verifying:
 * - Flyway migrations (V1 schema + V2 row-level security)
 * - Cross-tenant isolation enforced by Postgres RLS on non-superuser role {@code bugmemory_app}
 * - Secret redaction persistence guarantees
 * - Live SQL evaluation excluding each test bug's own record
 */
@SpringBootTest
@EnabledIf("isDockerAvailable")
class BugMemoryPostgresIntegrationTest {

    private static GenericContainer<?> postgres;

    static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable ex) {
            return false;
        }
    }

    @DynamicPropertySource
    static void registerPgProperties(DynamicPropertyRegistry registry) {
        if (!isDockerAvailable()) {
            return;
        }
        postgres = new GenericContainer<>(DockerImageName.parse("pgvector/pgvector:pg17"))
                .withExposedPorts(5432)
                .withEnv("POSTGRES_DB", "bugmemory")
                .withEnv("POSTGRES_USER", "bugmemory_owner")
                .withEnv("POSTGRES_PASSWORD", "owner_pass")
                .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2));
        postgres.start();

        String jdbcUrl = "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/bugmemory";
        try (Connection conn = DriverManager.getConnection(jdbcUrl, "bugmemory_owner", "owner_pass");
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE ROLE bugmemory_app WITH LOGIN PASSWORD 'app_pass' NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;");
        } catch (Exception ex) {
            throw new IllegalStateException("Failed creating bugmemory_app role in container", ex);
        }

        registry.add("spring.datasource.url", () -> jdbcUrl);
        registry.add("spring.datasource.username", () -> "bugmemory_app");
        registry.add("spring.datasource.password", () -> "app_pass");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.user", () -> "bugmemory_owner");
        registry.add("spring.flyway.password", () -> "owner_pass");
        registry.add("bugmemory.security.rls-enabled", () -> "true");
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private HybridSearchService searchService;

    @Autowired
    private RetrievalEvaluationService evaluationService;

    @Autowired
    private RedactionService redactionService;

    @Test
    void enforcesPostgresRowLevelSecuritySecretRedactionAndEvaluation() throws Exception {
        String ownerUrl = "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/bugmemory";
        try (Connection ownerConn = DriverManager.getConnection(ownerUrl, "bugmemory_owner", "owner_pass");
             Statement st = ownerConn.createStatement()) {
            st.execute("""
                    INSERT INTO repo (id, tenant_id, owner, name, full_name)
                    VALUES (1, 1, 'acme', 'app', 'acme/app'),
                           (2, 2, 'globex', 'secret', 'globex/secret')
                    ON CONFLICT DO NOTHING;
                    """);
            String safeBody = redactionService.redact(
                    "java.lang.NullPointerException token ghp_FAKE1234567890abcdefghijklmnopqrstuv\n\tat com.acme.Pay.run(Pay.java:10)");
            try (PreparedStatement ps = ownerConn.prepareStatement("""
                    INSERT INTO bug_record (id, tenant_id, repo_id, source_type, github_number,
                        title_redacted, body_redacted, state, exception_type, trace_signature, html_url)
                    VALUES (101, 1, 1, 'ISSUE', 1, 'NPE 1', ?, 'closed', 'NullPointerException', 'NullPointerException|Pay.run', 'https://github.com/acme/app/issues/1'),
                           (102, 1, 1, 'ISSUE', 2, 'NPE 2', ?, 'closed', 'NullPointerException', 'NullPointerException|Pay.run', 'https://github.com/acme/app/issues/2'),
                           (201, 2, 2, 'ISSUE', 1, 'Globex Secret Bug', 'Tenant 2 NPE', 'closed', 'NullPointerException', 'NullPointerException|Pay.run', 'https://github.com/globex/secret/issues/1')
                    ON CONFLICT DO NOTHING;
                    """)) {
                ps.setString(1, safeBody);
                ps.setString(2, safeBody);
                ps.executeUpdate();
            }
            st.execute("""
                    INSERT INTO fix (id, tenant_id, repo_id, bug_record_id, commit_sha, commit_url,
                        commit_message_redacted, changed_files, diff_redacted, link_source, link_confidence, evidence_ref)
                    VALUES (1001, 1, 1, 101, 'aaaa1111aaaa1111aaaa1111aaaa1111aaaa1111', 'https://github.com/acme/app/commit/aaaa1111',
                            'Null guard 1', '["Pay.java"]'::jsonb, '+if (p == null) return;', 'PR_CLOSING_KEYWORD', 0.90, 'PR #10'),
                           (1002, 1, 1, 102, 'bbbb2222bbbb2222bbbb2222bbbb2222bbbb2222', 'https://github.com/acme/app/commit/bbbb2222',
                            'Null guard 2', '["Pay.java"]'::jsonb, '+if (p == null) return;', 'PR_CLOSING_KEYWORD', 0.90, 'PR #11'),
                           (2001, 2, 2, 201, 'cccc3333cccc3333cccc3333cccc3333cccc3333', 'https://github.com/globex/secret/commit/cccc3333',
                            'Secret guard', '["Pay.java"]'::jsonb, '+secret', 'PR_CLOSING_KEYWORD', 0.90, 'PR #99')
                    ON CONFLICT DO NOTHING;
                    """);
            st.execute("""
                    INSERT INTO chunk (id, tenant_id, repo_id, bug_record_id, fix_id, chunk_index, chunk_type, content_redacted)
                    VALUES (5001, 1, 1, 101, 1001, 0, 'FIX_DIFF', '+if (p == null) return;'),
                           (5002, 1, 1, 102, 1002, 0, 'FIX_DIFF', '+if (p == null) return;'),
                           (6001, 2, 2, 201, 2001, 0, 'FIX_DIFF', '+secret')
                    ON CONFLICT DO NOTHING;
                    """);
        }

        // 1. Assert raw secret never exists in Postgres
        Integer secretCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bug_record WHERE body_redacted LIKE '%ghp_FAKE%'", Integer.class);
        assertThat(secretCount).isZero();

        // 2. Assert Tenant 1 ADMIN search NEVER receives Tenant 2 bugs/repos due to Postgres RLS
        TenantPrincipal tenant1 = new TenantPrincipal(1L, 0L, "admin", "ADMIN");
        SearchResponse response = TenantContext.runAs(tenant1, () ->
                searchService.search(new SearchRequest("java.lang.NullPointerException\n\tat com.acme.Pay.run(Pay.java:10)", null)));
        assertThat(response.matches()).isNotEmpty();
        assertThat(response.matches()).noneMatch(m -> m.repositoryFullName().contains("globex"));

        // 3. Assert live Postgres evaluation runs cleanly across all modes with 0 self leaks
        EvaluationReport report = TenantContext.runAs(tenant1, () ->
                evaluationService.evaluateDatabaseFixedBugs("acme/app"));
        assertThat(report.datasetSize()).isEqualTo(2);
        assertThat(report.metrics()).allSatisfy(m -> assertThat(m.selfLeakCount()).isZero());
    }
}
