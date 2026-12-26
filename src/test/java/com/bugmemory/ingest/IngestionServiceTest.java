package com.bugmemory.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.config.BugMemoryProperties.AiProperties;
import com.bugmemory.config.BugMemoryProperties.GitHubProperties;
import com.bugmemory.config.BugMemoryProperties.SearchProperties;
import com.bugmemory.config.BugMemoryProperties.SecurityProperties;
import com.bugmemory.ingest.GitHubModels.FixLinkCandidate;
import com.bugmemory.ingest.GitHubModels.GitHubCommitDto;
import com.bugmemory.ingest.GitHubModels.GitHubIssueDto;
import com.bugmemory.ingest.GitHubModels.GitHubPullRequestDto;
import com.bugmemory.ingest.GitHubModels.IngestionJobSummary;
import com.bugmemory.ingest.GitHubModels.PaginatedResult;
import com.bugmemory.ingest.GitHubModels.TimelineEventDto;
import com.bugmemory.parse.TraceSignatureService.TraceSignatureResult;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.EmbeddingProvider;
import com.bugmemory.security.AuditLogRepository;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TokenCryptoService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IngestionServiceTest {

    @Test
    void redactsSecretsEncryptsTokenAtRestChunksRecordsAndSupportsEtagIdempotentRerun() {
        GitHubApiClient apiClient = mock(GitHubApiClient.class);
        RedactionService redaction = new RedactionService();
        TokenCryptoService crypto = new TokenCryptoService(new BugMemoryProperties(
                new GitHubProperties("https://api.github.com", List.of("api.github.com"), "", "", 10, 16000, 12000),
                new SearchProperties(3, 60, 0.012, 1.4, 1.0, 1.0, 0.008),
                new AiProperties(50000, 3500, 500, 1536),
                new SecurityProperties("test-master-secret", "admin", "", "", 60, 32768, true)
        ));
        InMemoryIngestionRepository repoStore = new InMemoryIngestionRepository();
        AuditLogRepository auditRepo = mock(AuditLogRepository.class);
        AuditLogService auditService = new AuditLogService(auditRepo, redaction);
        EmbeddingProvider embeddingProvider = text -> Optional.of(new float[]{0.25f, 0.75f});
        ChunkingIndexer indexer = new ChunkingIndexer(repoStore, redaction, Optional.of(embeddingProvider));

        Instant t1 = Instant.parse("2026-12-06T10:00:00Z");
        IngestionService service = new IngestionService(
                apiClient,
                new FixLinker(),
                redaction,
                repoStore,
                indexer,
                crypto,
                auditService,
                Optional.of(txt -> new TraceSignatureResult("NullPointerException", "NullPointerException|BillingService.charge")),
                Clock.fixed(t1, ZoneOffset.UTC)
        );

        String secretRepoToken = "github_pat_readOnly1234567890abcdefghij";
        when(apiClient.fetchClosedIssues("acme", "billing", null, null, secretRepoToken)).thenReturn(
                new PaginatedResult<>(List.of(
                        new GitHubIssueDto(10, "NPE for alice@corp.com",
                                "secret=ghp_1234567890abcdefghij1234567890abcd\njava.lang.NullPointerException",
                                "closed", "https://github.com/acme/billing/issues/10", t1)
                ), "\"etag-1\"", false)
        );
        when(apiClient.fetchMergedPullRequests("acme", "billing", null, secretRepoToken)).thenReturn(List.of(
                new GitHubPullRequestDto(20, "Fix card null", "Fixes #10", "closed", t1, "sha-10",
                        "https://github.com/acme/billing/pull/20", t1)
        ));
        when(apiClient.fetchRecentCommitShas("acme", "billing", null, secretRepoToken)).thenReturn(List.of("sha-10"));
        when(apiClient.fetchIssueTimeline("acme", "billing", 10, secretRepoToken)).thenReturn(List.of(
                new TimelineEventDto("closed", "sha-10", null, null, null, null)
        ));
        when(apiClient.fetchCommitDetail("acme", "billing", "sha-10", secretRepoToken)).thenReturn(
                new GitHubCommitDto("sha-10", "Fix NPE for 10.1.2.3", "+if (card == null) return;",
                        List.of("BillingService.java"), "https://github.com/acme/billing/commit/sha-10", t1)
        );

        IngestionJobSummary run1 = service.ingestRepository(7L, "admin", "acme", "billing", secretRepoToken);

        assertThat(run1.status()).isEqualTo("COMPLETED");
        assertThat(run1.recordsProcessed()).isEqualTo(1);
        assertThat(repoStore.repo.encryptedToken()).startsWith("v1:").doesNotContain(secretRepoToken);
        assertThat(repoStore.storedIssue.title()).doesNotContain("alice@corp.com").contains("[REDACTED_EMAIL]");
        assertThat(repoStore.storedIssue.body()).doesNotContain("ghp_1234567890").contains("[REDACTED_TOKEN]");
        assertThat(repoStore.chunks).hasSize(2);
        assertThat(repoStore.chunks).allSatisfy(c -> {
            assertThat(c.content()).doesNotContain("ghp_1234567890").doesNotContain("10.1.2.3");
            assertThat(c.embedding()).containsExactly(0.25f, 0.75f);
        });

        // Second run with ETag 304 Not Modified skips extra API calls cleanly
        when(apiClient.fetchClosedIssues("acme", "billing", t1, "\"etag-1\"", secretRepoToken))
                .thenReturn(new PaginatedResult<>(List.of(), "\"etag-1\"", true));

        IngestionJobSummary run2 = service.ingestRepository(7L, "admin", "acme", "billing", null);
        assertThat(run2.status()).isEqualTo("COMPLETED");
        assertThat(run2.recordsProcessed()).isZero();
    }

    private static final class InMemoryIngestionRepository implements IngestionRepository {
        private record ChunkRow(long fixId, int idx, String type, String content, float[] embedding) {
        }

        private RepoState repo;
        private GitHubIssueDto storedIssue;
        private GitHubCommitDto storedCommit;
        private final List<ChunkRow> chunks = new ArrayList<>();

        @Override
        public RepoState upsertRepo(long tenantId, String owner, String name, String encryptedToken, String keyVersion) {
            String token = encryptedToken != null ? encryptedToken : (repo == null ? null : repo.encryptedToken());
            String etag = repo == null ? null : repo.lastEtag();
            Instant synced = repo == null ? null : repo.lastSyncedAt();
            repo = new RepoState(1L, tenantId, owner + "/" + name, token, etag, synced);
            return repo;
        }

        @Override
        public long createJob(long tenantId, long repoId, String status) {
            return 100L;
        }

        @Override
        public void markJobRunning(long tenantId, long jobId) {
        }

        @Override
        public void completeJob(long tenantId, long jobId, long repoId, String etag, Instant syncedAt, int recordsProcessed) {
            repo = new RepoState(repo.id(), repo.tenantId(), repo.fullName(), repo.encryptedToken(), etag, syncedAt);
        }

        @Override
        public void failJob(long tenantId, long jobId, String errorRedacted) {
        }

        @Override
        public long upsertBugRecord(long tenantId, long repoId, String sourceType, GitHubIssueDto issue,
                String exceptionType, String traceSignature) {
            this.storedIssue = issue;
            return 200L;
        }

        @Override
        public Set<Integer> findKnownIssueNumbers(long tenantId, long repoId) {
            return storedIssue == null ? Set.of() : Set.of(storedIssue.number());
        }

        @Override
        public Optional<Long> findBugRecordId(long tenantId, long repoId, String sourceType, int githubNumber) {
            return storedIssue != null && storedIssue.number() == githubNumber ? Optional.of(200L) : Optional.empty();
        }

        @Override
        public Optional<Long> upsertFix(long tenantId, long repoId, long bugRecordId, FixLinkCandidate link,
                GitHubCommitDto redactedCommit) {
            this.storedCommit = redactedCommit;
            return Optional.of(300L);
        }

        @Override
        public void upsertChunk(long tenantId, long repoId, long bugRecordId, long fixId, int chunkIndex,
                String chunkType, String contentRedacted, float[] embedding) {
            chunks.add(new ChunkRow(fixId, chunkIndex, chunkType, contentRedacted, embedding));
        }

        @Override
        public List<BugChunkTarget> findFixTargetsForChunking(long tenantId, long repoId) {
            if (storedIssue == null || storedCommit == null) {
                return List.of();
            }
            return List.of(new BugChunkTarget(
                    200L, 300L, storedIssue.title(), storedIssue.body(),
                    storedCommit.message(), storedCommit.diff()));
        }

        @Override
        public Optional<RepoState> findRepoByFullName(long tenantId, String fullName) {
            return Optional.ofNullable(repo);
        }
    }
}
