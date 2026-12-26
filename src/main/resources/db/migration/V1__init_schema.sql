CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE app_user (
    id                 BIGSERIAL PRIMARY KEY,
    tenant_id          BIGINT NOT NULL,
    username           VARCHAR(120) NOT NULL UNIQUE,
    password_hash      VARCHAR(255) NOT NULL,
    role               VARCHAR(32) NOT NULL,
    daily_token_limit  INT NOT NULL DEFAULT 50000,
    tokens_used_today  INT NOT NULL DEFAULT 0,
    quota_reset_date   DATE NOT NULL DEFAULT CURRENT_DATE,
    enabled            BOOLEAN NOT NULL DEFAULT TRUE,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE repo (
    id                 BIGSERIAL PRIMARY KEY,
    tenant_id          BIGINT NOT NULL,
    owner              VARCHAR(120) NOT NULL,
    name               VARCHAR(120) NOT NULL,
    full_name          VARCHAR(255) NOT NULL,
    encrypted_token    TEXT,
    token_key_version  VARCHAR(32),
    last_etag          VARCHAR(255),
    last_synced_at     TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, full_name)
);

CREATE TABLE user_repo_access (
    user_id     BIGINT NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    repo_id     BIGINT NOT NULL REFERENCES repo(id) ON DELETE CASCADE,
    permission  VARCHAR(32) NOT NULL DEFAULT 'READ',
    PRIMARY KEY (user_id, repo_id)
);

CREATE TABLE ingestion_job (
    id                 BIGSERIAL PRIMARY KEY,
    tenant_id          BIGINT NOT NULL,
    repo_id            BIGINT NOT NULL REFERENCES repo(id) ON DELETE CASCADE,
    status             VARCHAR(32) NOT NULL,
    started_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at        TIMESTAMPTZ,
    cursor_updated_at  TIMESTAMPTZ,
    records_processed  INT NOT NULL DEFAULT 0,
    error_redacted     TEXT
);

CREATE TABLE bug_record (
    id               BIGSERIAL PRIMARY KEY,
    tenant_id        BIGINT NOT NULL,
    repo_id          BIGINT NOT NULL REFERENCES repo(id) ON DELETE CASCADE,
    source_type      VARCHAR(16) NOT NULL,
    github_number    INT NOT NULL,
    title_redacted   TEXT NOT NULL,
    body_redacted    TEXT NOT NULL DEFAULT '',
    state            VARCHAR(32) NOT NULL,
    exception_type   VARCHAR(255),
    trace_signature  VARCHAR(512),
    html_url         TEXT NOT NULL,
    updated_at       TIMESTAMPTZ,
    UNIQUE (repo_id, source_type, github_number)
);

CREATE INDEX idx_bug_record_tenant_sig ON bug_record (tenant_id, trace_signature);

CREATE TABLE fix (
    id                       BIGSERIAL PRIMARY KEY,
    tenant_id                BIGINT NOT NULL,
    repo_id                  BIGINT NOT NULL REFERENCES repo(id) ON DELETE CASCADE,
    bug_record_id            BIGINT NOT NULL REFERENCES bug_record(id) ON DELETE CASCADE,
    commit_sha               VARCHAR(40) NOT NULL,
    commit_url               TEXT NOT NULL,
    commit_message_redacted  TEXT NOT NULL DEFAULT '',
    changed_files            JSONB NOT NULL DEFAULT '[]'::jsonb,
    diff_redacted            TEXT NOT NULL DEFAULT '',
    link_source              VARCHAR(64) NOT NULL,
    link_confidence          NUMERIC(3, 2) NOT NULL,
    evidence_ref             TEXT NOT NULL,
    committed_at             TIMESTAMPTZ,
    UNIQUE (repo_id, bug_record_id, commit_sha)
);

CREATE INDEX idx_fix_repo_committed ON fix (repo_id, committed_at DESC);

CREATE TABLE chunk (
    id                BIGSERIAL PRIMARY KEY,
    tenant_id         BIGINT NOT NULL,
    repo_id           BIGINT NOT NULL REFERENCES repo(id) ON DELETE CASCADE,
    bug_record_id     BIGINT NOT NULL REFERENCES bug_record(id) ON DELETE CASCADE,
    fix_id            BIGINT NOT NULL REFERENCES fix(id) ON DELETE CASCADE,
    chunk_index       INT NOT NULL,
    chunk_type        VARCHAR(32) NOT NULL,
    content_redacted  TEXT NOT NULL,
    content_tsv       TSVECTOR GENERATED ALWAYS AS (to_tsvector('english', COALESCE(content_redacted, ''))) STORED,
    embedding         VECTOR(${embedding_dimensions}),
    UNIQUE (fix_id, chunk_index)
);

CREATE INDEX idx_chunk_tenant_repo ON chunk (tenant_id, repo_id);
CREATE INDEX idx_chunk_tsv ON chunk USING GIN (content_tsv);
CREATE INDEX idx_chunk_embedding ON chunk USING hnsw (embedding vector_cosine_ops);

CREATE TABLE feedback (
    id                 BIGSERIAL PRIMARY KEY,
    tenant_id          BIGINT NOT NULL,
    repo_id            BIGINT NOT NULL REFERENCES repo(id) ON DELETE CASCADE,
    user_id            BIGINT REFERENCES app_user(id) ON DELETE SET NULL,
    bug_record_id      BIGINT NOT NULL REFERENCES bug_record(id) ON DELETE CASCADE,
    query_fingerprint  VARCHAR(64) NOT NULL,
    helpful            BOOLEAN NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_feedback_bug_record ON feedback (tenant_id, bug_record_id);

CREATE TABLE audit_log (
    id                BIGSERIAL PRIMARY KEY,
    tenant_id         BIGINT NOT NULL,
    actor_username    VARCHAR(120) NOT NULL,
    action            VARCHAR(64) NOT NULL,
    target_type       VARCHAR(64),
    target_id         VARCHAR(120),
    outcome           VARCHAR(32) NOT NULL,
    details_redacted  TEXT NOT NULL DEFAULT '',
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_log_tenant_time ON audit_log (tenant_id, created_at DESC);
