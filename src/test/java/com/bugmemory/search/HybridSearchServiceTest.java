package com.bugmemory.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.config.BugMemoryProperties.AiProperties;
import com.bugmemory.config.BugMemoryProperties.GitHubProperties;
import com.bugmemory.config.BugMemoryProperties.SearchProperties;
import com.bugmemory.config.BugMemoryProperties.SecurityProperties;
import com.bugmemory.parse.NoiseStripper;
import com.bugmemory.parse.StackTraceParser;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.SearchModels.BugCandidateRow;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.SearchMatch;
import com.bugmemory.search.SearchModels.SearchRequest;
import com.bugmemory.search.SearchModels.SearchResponse;
import com.bugmemory.security.AuditLogRepository;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class HybridSearchServiceTest {

    private static BugMemoryProperties properties(double minRrfScore) {
        return new BugMemoryProperties(
                new GitHubProperties("https://api.github.com", List.of("api.github.com"), "", "", 10, 16000, 12000),
                new SearchProperties(3, 60, minRrfScore, 1.4, 1.0, 1.0, 0.008),
                new AiProperties(50000, 3500, 500, 1536),
                new SecurityProperties("", "admin", "", "", 60, 32768, true)
        );
    }

    @Test
    void mergesThreeSignalsByRrfDedupesBySignatureFlagsStaleFixAndRedactsBeforeEmbedding() {
        RedactionService redaction = new RedactionService();
        StackTraceParser parser = new StackTraceParser(new NoiseStripper(), redaction, 32768);
        EmbeddingProvider embeddingProvider = mock(EmbeddingProvider.class);
        when(embeddingProvider.isEnabled()).thenReturn(true);
        when(embeddingProvider.embed(anyString())).thenReturn(Optional.of(new float[]{1.0f, 0.0f}));

        Instant tOld = Instant.parse("2026-10-01T10:00:00Z");
        BugCandidateRow bug1 = candidate(1L, "acme/pay", 10, "Billing NPE",
                "NullPointerException|BillingService.charge", "sha-1",
                List.of("src/BillingService.java"), tOld, 101L);
        BugCandidateRow bug1DuplicateSig = candidate(2L, "acme/pay", 11, "Duplicate Billing NPE",
                "NullPointerException|BillingService.charge", "sha-2",
                List.of("src/BillingService.java"), tOld, 102L);
        BugCandidateRow bug3 = candidate(3L, "acme/pay", 12, "Auth NPE",
                "NullPointerException|AuthService.verify", "sha-3",
                List.of("src/AuthService.java"), tOld, 103L);
        BugCandidateRow bug4 = candidate(4L, "acme/pay", 13, "Gateway Timeout",
                "SocketTimeoutException|GatewayClient.call", "sha-4",
                List.of("src/GatewayClient.java"), tOld, 104L);

        SearchStore store = new SearchStore() {
            @Override
            public List<BugCandidateRow> findBySignature(TenantPrincipal p, String repo, String sig, String ex,
                    int limit, Long exclBug, String exclSha) {
                return List.of(bug1, bug1DuplicateSig, bug3).stream()
                        .filter(b -> exclBug == null || b.bugRecordId() != exclBug)
                        .toList();
            }

            @Override
            public List<BugCandidateRow> findByKeyword(TenantPrincipal p, String repo, String q, int limit,
                    Long exclBug, String exclSha) {
                return List.of(bug1, bug3, bug4).stream()
                        .filter(b -> exclBug == null || b.bugRecordId() != exclBug)
                        .toList();
            }

            @Override
            public List<BugCandidateRow> findByVector(TenantPrincipal p, String repo, float[] emb, int limit,
                    Long exclBug, String exclSha) {
                return List.of(bug1DuplicateSig, bug1, bug4).stream()
                        .filter(b -> exclBug == null || b.bugRecordId() != exclBug)
                        .toList();
            }

            @Override
            public List<RetrievedChunk> findChunksForBugRecord(long tenantId, long bugRecordId) {
                return List.of(new RetrievedChunk(bugRecordId * 100, "BUG_REPORT", "redacted evidence"));
            }

            @Override
            public Map<Long, long[]> findFeedbackCounts(long tenantId, List<Long> bugRecordIds) {
                return Map.of(1L, new long[]{5L, 0L});
            }

            @Override
            public int countNewerCommitsTouchingFiles(long tenantId, long repoId, Instant committedAt, List<String> files) {
                return files.contains("src/BillingService.java") ? 2 : 0;
            }
        };

        AuditLogService audit = new AuditLogService(mock(AuditLogRepository.class), redaction);
        HybridSearchService service = new HybridSearchService(
                parser, store, embeddingProvider, new StaleFixDetector(store), audit, properties(0.012));

        String rawTrace = """
                2026-12-06T12:00:00Z ERROR token=ghp_1234567890abcdefghij1234567890abcd user=bob@corp.com
                java.lang.NullPointerException: card is null
                    at com.acme.BillingService.charge(BillingService.java:84)
                """;

        SearchResponse response = TenantContext.runAs(new TenantPrincipal(1L, 5L, "bob", "USER"), () ->
                service.search(new SearchRequest(rawTrace, "acme/pay")));

        // Verify fake secret was redacted before embedding
        verify(embeddingProvider).embed(argThat(txt ->
                !txt.contains("ghp_1234567890") && !txt.contains("bob@corp.com")));

        assertThat(response.weakMatch()).isFalse();
        // Bug #1 and Bug #2 shared traceSignature -> deduped to Bug #1; RRF ranks [1, 4, 3]
        assertThat(response.matches()).extracting(SearchMatch::bugRecordId).containsExactly(1L, 4L, 3L);

        SearchMatch top = response.matches().getFirst();
        assertThat(top.matchedSignals().exactSignatureMatch()).isTrue();
        assertThat(top.matchedSignals().signatureRank()).isEqualTo(1);
        assertThat(top.matchedSignals().keywordRank()).isEqualTo(1);
        assertThat(top.matchedSignals().vectorRank()).isEqualTo(2);
        assertThat(top.matchedSignals().feedbackBoost()).isGreaterThan(0.0);
        assertThat(top.staleFixInfo().stale()).isTrue();
        assertThat(top.staleFixInfo().newerFixCount()).isEqualTo(2);
        assertThat(top.retrievedChunks()).extracting(RetrievedChunk::chunkId).containsExactly(100L);
    }

    @Test
    void returnsNoSimilarBugFoundWhenBelowRrfThresholdAndRequiresTenantContext() {
        RedactionService redaction = new RedactionService();
        StackTraceParser parser = new StackTraceParser(new NoiseStripper(), redaction, 32768);
        EmbeddingProvider disabledEmbed = txt -> Optional.empty();
        SearchStore emptyStore = new SearchStore() {
            @Override public List<BugCandidateRow> findBySignature(TenantPrincipal p, String r, String s, String e, int l, Long ex1, String ex2) { return List.of(); }
            @Override public List<BugCandidateRow> findByKeyword(TenantPrincipal p, String r, String q, int l, Long ex1, String ex2) { return List.of(); }
            @Override public List<BugCandidateRow> findByVector(TenantPrincipal p, String r, float[] v, int l, Long ex1, String ex2) { return List.of(); }
            @Override public List<RetrievedChunk> findChunksForBugRecord(long t, long b) { return List.of(); }
            @Override public Map<Long, long[]> findFeedbackCounts(long t, List<Long> ids) { return Map.of(); }
            @Override public int countNewerCommitsTouchingFiles(long t, long r, Instant c, List<String> f) { return 0; }
        };

        HybridSearchService service = new HybridSearchService(
                parser, emptyStore, disabledEmbed, new StaleFixDetector(emptyStore),
                new AuditLogService(mock(AuditLogRepository.class), redaction), properties(0.05));

        assertThatThrownBy(() -> service.search(new SearchRequest("java.lang.VerifyError", null)))
                .isInstanceOf(IllegalStateException.class);

        SearchResponse weak = TenantContext.runAs(new TenantPrincipal(1L, 1L, "alice", "USER"), () ->
                service.search(new SearchRequest("java.lang.OutOfMemoryError", null)));

        assertThat(weak.weakMatch()).isTrue();
        assertThat(weak.statusMessage()).isEqualTo("No similar bug found");
        assertThat(weak.matches()).isEmpty();
    }

    private static BugCandidateRow candidate(
            long bugId, String repo, int num, String title, String sig,
            String sha, List<String> files, Instant committedAt, long chunkId
    ) {
        return new BugCandidateRow(
                bugId, 10L, repo, num, title, "body",
                "NullPointerException", sig, bugId * 10, sha,
                "https://github.com/" + repo + "/commit/" + sha,
                "Fix commit", files, "+if (x == null) return;",
                new BigDecimal("1.00"), committedAt,
                chunkId, "BUG_REPORT", title, 1.0
        );
    }
}
