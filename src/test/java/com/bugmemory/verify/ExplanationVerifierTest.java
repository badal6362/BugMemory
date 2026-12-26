package com.bugmemory.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bugmemory.explain.ExplainModels.VerifiedExplanationResult;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.SearchModels.MatchedSignals;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.SearchMatch;
import com.bugmemory.search.SearchModels.StaleFixInfo;
import com.bugmemory.security.AuditLogRepository;
import com.bugmemory.security.AuditLogService;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExplanationVerifierTest {

    private final VerificationCommitLookup commitLookup = mock(VerificationCommitLookup.class);
    private final RedactionService redaction = new RedactionService();
    private final AuditLogService audit = new AuditLogService(mock(AuditLogRepository.class), redaction);
    private final ExplanationVerifier verifier = new ExplanationVerifier(commitLookup, redaction, audit);

    private static SearchMatch sampleMatch() {
        return new SearchMatch(
                10L, 5L, "acme/billing", 42, "NPE on missing card",
                "NullPointerException|BillingService.charge", 20L,
                "abc1234", "https://github.com/acme/billing/commit/abc1234",
                "Guard null card", List.of("BillingService.java"), "+if (card == null) return;",
                new BigDecimal("1.00"), 0.045,
                new MatchedSignals(1, 1, null, 0.045, 0.0, true),
                StaleFixInfo.fresh(),
                List.of(
                        new RetrievedChunk(101L, "BUG_REPORT", "NullPointerException in BillingService"),
                        new RetrievedChunk(102L, "FIX_DIFF", "+if (card == null) return;")
                )
        );
    }

    @Test
    void acceptsValidStrictJsonWithRetrievedCitationsAndVerifiedRepoCommit() {
        when(commitLookup.isVerifiedRepoCommit(1L, 5L, "https://github.com/acme/billing/commit/abc1234", "abc1234"))
                .thenReturn(true);

        String json = """
                {
                  "summary": "Customer card was null during charge.",
                  "rootCause": "BillingService.charge dereferenced card without null check.",
                  "fixApplied": "Commit abc1234 added a null guard on card.",
                  "citedChunkIds": [101, 102],
                  "commitUrl": "https://github.com/acme/billing/commit/abc1234"
                }
                """;

        VerifiedExplanationResult result = verifier.verify(1L, sampleMatch(), json);

        assertThat(result.verified()).isTrue();
        assertThat(result.explanation().citedChunkIds()).containsExactly(101L, 102L);
        assertThat(result.explanation().commitUrl()).isEqualTo("https://github.com/acme/billing/commit/abc1234");
    }

    @Test
    void rejectsUnretrievedChunkCitationUnknownCommitUrlAndExtraJsonFields() {
        when(commitLookup.isVerifiedRepoCommit(1L, 5L, "https://github.com/acme/billing/commit/abc1234", "abc1234"))
                .thenReturn(true);

        // 1. Unretrieved chunk ID 999
        String badCitation = """
                {"summary":"s","rootCause":"r","fixApplied":"f","citedChunkIds":[101,999],"commitUrl":"https://github.com/acme/billing/commit/abc1234"}
                """;
        assertThat(verifier.verify(1L, sampleMatch(), badCitation).verified()).isFalse();

        // 2. Fabricated commit URL
        String badUrl = """
                {"summary":"s","rootCause":"r","fixApplied":"f","citedChunkIds":[101],"commitUrl":"https://github.com/evil/repo/commit/deadbeef"}
                """;
        assertThat(verifier.verify(1L, sampleMatch(), badUrl).verified()).isFalse();

        // 3. Unknown schema property
        String extraField = """
                {"summary":"s","rootCause":"r","fixApplied":"f","citedChunkIds":[101],"commitUrl":"https://github.com/acme/billing/commit/abc1234","injected":true}
                """;
        assertThat(verifier.verify(1L, sampleMatch(), extraField).verified()).isFalse();

        // 4. Commit missing in repo lookup
        when(commitLookup.isVerifiedRepoCommit(1L, 5L, "https://github.com/acme/billing/commit/abc1234", "abc1234"))
                .thenReturn(false);
        String validShapeUnverifiedDb = """
                {"summary":"s","rootCause":"r","fixApplied":"f","citedChunkIds":[101],"commitUrl":"https://github.com/acme/billing/commit/abc1234"}
                """;
        assertThat(verifier.verify(1L, sampleMatch(), validShapeUnverifiedDb).verified()).isFalse();
    }
}
