package com.bugmemory.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class MigrationResourceTests {

    @Test
    void schemaMigrationDefinesAllRequiredTablesAndIndexes() throws IOException {
        String v1 = new ClassPathResource("db/migration/V1__init_schema.sql")
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(v1).contains("CREATE EXTENSION IF NOT EXISTS vector;");
        assertThat(v1).contains("CREATE TABLE app_user");
        assertThat(v1).contains("CREATE TABLE repo");
        assertThat(v1).contains("CREATE TABLE user_repo_access");
        assertThat(v1).contains("CREATE TABLE ingestion_job");
        assertThat(v1).contains("CREATE TABLE bug_record");
        assertThat(v1).contains("CREATE TABLE fix");
        assertThat(v1).contains("link_confidence");
        assertThat(v1).contains("CREATE TABLE chunk");
        assertThat(v1).contains("VECTOR(${embedding_dimensions})");
        assertThat(v1).contains("USING hnsw (embedding vector_cosine_ops)");
        assertThat(v1).contains("USING GIN (content_tsv)");
        assertThat(v1).contains("CREATE TABLE feedback");
        assertThat(v1).contains("CREATE TABLE audit_log");
    }

    @Test
    void rlsMigrationForcesRowLevelSecurityAcrossAllTenantTables() throws IOException {
        String v2 = new ClassPathResource("db/migration/V2__enable_rls.sql")
                .getContentAsString(StandardCharsets.UTF_8);

        for (String table : new String[]{"repo", "ingestion_job", "bug_record", "fix", "chunk", "feedback", "audit_log"}) {
            assertThat(v2).contains("ALTER TABLE " + table + " ENABLE ROW LEVEL SECURITY;");
            assertThat(v2).contains("ALTER TABLE " + table + " FORCE ROW LEVEL SECURITY;");
            assertThat(v2).contains("CREATE POLICY tenant_isolation_" + table + " ON " + table);
        }
        assertThat(v2).contains("app.current_tenant_id");
        assertThat(v2).contains("bugmemory_app");
    }

    @Test
    void feedbackReasonMigrationAddsReasonColumnIdempotently() throws IOException {
        String v3 = new ClassPathResource("db/migration/V3__add_feedback_reason.sql")
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(v3).contains("ALTER TABLE feedback");
        assertThat(v3).contains("ADD COLUMN IF NOT EXISTS reason VARCHAR(120)");
    }
}
