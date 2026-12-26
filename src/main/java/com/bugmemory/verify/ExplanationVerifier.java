package com.bugmemory.verify;

import com.bugmemory.explain.ExplainModels.ExplanationPayload;
import com.bugmemory.explain.ExplainModels.VerifiedExplanationResult;
import com.bugmemory.ingest.FixLinker;
import com.bugmemory.observability.BugMemoryMetricsService;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.SearchMatch;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Deterministic verifier that parses the explainer's strict JSON output and
 * rejects any citation ID not in the retrieved chunk set or any commit URL
 * that does not belong to an actual ingested commit of the configured repo.
 */
@Service
public class ExplanationVerifier {

    private final VerificationCommitLookup commitLookup;
    private final RedactionService redactionService;
    private final AuditLogService auditLogService;
    private final ObjectMapper strictMapper;
    private final Optional<BugMemoryMetricsService> metricsService;

    @Autowired
    public ExplanationVerifier(
            VerificationCommitLookup commitLookup,
            RedactionService redactionService,
            AuditLogService auditLogService,
            ObjectProvider<BugMemoryMetricsService> metricsServiceProvider
    ) {
        this(commitLookup, redactionService, auditLogService,
                Optional.ofNullable(metricsServiceProvider.getIfAvailable()));
    }

    public ExplanationVerifier(
            VerificationCommitLookup commitLookup,
            RedactionService redactionService,
            AuditLogService auditLogService
    ) {
        this(commitLookup, redactionService, auditLogService, Optional.empty());
    }

    private ExplanationVerifier(
            VerificationCommitLookup commitLookup,
            RedactionService redactionService,
            AuditLogService auditLogService,
            Optional<BugMemoryMetricsService> metricsService
    ) {
        this.commitLookup = commitLookup;
        this.redactionService = redactionService;
        this.auditLogService = auditLogService;
        this.metricsService = metricsService;
        this.strictMapper = JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    public VerifiedExplanationResult verify(long tenantId, SearchMatch match, String rawJson) {
        long t0 = System.nanoTime();
        if (match == null || rawJson == null || rawJson.isBlank()) {
            return reject(tenantId, match, "Empty explanation payload");
        }

        String normalizedJson = stripOptionalCodeFence(rawJson.trim());
        ExplanationPayload payload;
        try {
            payload = strictMapper.readValue(normalizedJson, ExplanationPayload.class);
        } catch (Exception ex) {
            return reject(tenantId, match, "Explanation failed strict JSON schema validation");
        }

        if (isBlank(payload.summary()) || isBlank(payload.rootCause()) || isBlank(payload.fixApplied())) {
            return reject(tenantId, match, "Explanation missing required summary/rootCause/fixApplied fields");
        }

        if (payload.citedChunkIds() == null || payload.citedChunkIds().isEmpty()) {
            return reject(tenantId, match, "Explanation did not cite any retrieved chunk IDs");
        }

        Set<Long> retrievedIds = match.retrievedChunks() == null
                ? Set.of()
                : match.retrievedChunks().stream().map(RetrievedChunk::chunkId).collect(Collectors.toSet());

        for (Long citedId : payload.citedChunkIds()) {
            if (citedId == null || !retrievedIds.contains(citedId)) {
                return reject(tenantId, match, "Rejected unretrieved chunk citation: " + citedId);
            }
        }

        String expectedCanonicalUrl = FixLinker.canonicalCommitUrl(match.repositoryFullName(), match.commitSha());
        if (isBlank(payload.commitUrl())
                || !expectedCanonicalUrl.equals(payload.commitUrl().trim())
                || !payload.commitUrl().trim().equals(match.commitUrl())
                || !commitLookup.isVerifiedRepoCommit(tenantId, match.repoId(), payload.commitUrl().trim(), match.commitSha())) {
            return reject(tenantId, match, "Rejected unverified or mismatched commit URL");
        }

        // Defense-in-depth: redact any accidental sensitive tokens from prose fields
        ExplanationPayload sanitized = new ExplanationPayload(
                redactionService.redact(payload.summary()),
                redactionService.redact(payload.rootCause()),
                redactionService.redact(payload.fixApplied()),
                payload.citedChunkIds(),
                expectedCanonicalUrl
        );

        auditRecord(tenantId, match, "VERIFIED", "chunks=" + sanitized.citedChunkIds().size());
        metricsService.ifPresent(m -> m.recordVerifierOutcome(true, System.nanoTime() - t0));
        return VerifiedExplanationResult.verified(sanitized);
    }

    private VerifiedExplanationResult reject(long tenantId, SearchMatch match, String reason) {
        auditRecord(tenantId, match, "REJECTED", reason);
        metricsService.ifPresent(m -> m.recordVerifierOutcome(false, 0L));
        return VerifiedExplanationResult.rejected(reason);
    }

    private void auditRecord(long tenantId, SearchMatch match, String outcome, String details) {
        String actor = TenantContext.current().map(TenantPrincipal::username).orElse("system");
        String targetId = match == null ? "none" : String.valueOf(match.bugRecordId());
        auditLogService.record(tenantId, actor, "EXPLANATION_VERIFY", "BUG_RECORD", targetId, outcome, details);
    }

    private static String stripOptionalCodeFence(String text) {
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                return text.substring(firstNewline + 1, lastFence).trim();
            }
        }
        return text;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
