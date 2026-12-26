package com.bugmemory.search;

import com.bugmemory.parse.ParsedStackTrace;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class SearchModels {

    private SearchModels() {
    }

    public enum RetrievalMode {
        HYBRID,
        SIGNATURE_ONLY,
        KEYWORD_ONLY,
        VECTOR_ONLY
    }

    public record SearchRequest(
            String rawStackTrace,
            String repositoryFullName,
            RetrievalMode mode,
            Long excludeBugRecordId,
            String excludeCommitSha
    ) {
        public SearchRequest(String rawStackTrace, String repositoryFullName) {
            this(rawStackTrace, repositoryFullName, RetrievalMode.HYBRID, null, null);
        }

        public RetrievalMode effectiveMode() {
            return mode == null ? RetrievalMode.HYBRID : mode;
        }
    }

    public record RetrievedChunk(
            long chunkId,
            String chunkType,
            String contentRedacted
    ) {
    }

    public record BugCandidateRow(
            long bugRecordId,
            long repoId,
            String repositoryFullName,
            int githubNumber,
            String titleRedacted,
            String bodyRedacted,
            String exceptionType,
            String traceSignature,
            long fixId,
            String commitSha,
            String commitUrl,
            String commitMessageRedacted,
            List<String> changedFiles,
            String diffRedacted,
            BigDecimal linkConfidence,
            Instant committedAt,
            long chunkId,
            String chunkType,
            String chunkContentRedacted,
            double signalScore
    ) {
    }

    public record StaleFixInfo(
            boolean stale,
            int newerFixCount,
            List<String> overlappingFiles,
            String warningMessage
    ) {
        public static StaleFixInfo fresh() {
            return new StaleFixInfo(false, 0, List.of(), "");
        }
    }

    public record MatchedSignals(
            Integer signatureRank,
            Integer keywordRank,
            Integer vectorRank,
            double rrfScore,
            double feedbackBoost,
            boolean exactSignatureMatch
    ) {
    }

    public record SearchMatch(
            long bugRecordId,
            long repoId,
            String repositoryFullName,
            int githubNumber,
            String titleRedacted,
            String traceSignature,
            long fixId,
            String commitSha,
            String commitUrl,
            String commitMessageRedacted,
            List<String> changedFiles,
            String diffRedacted,
            BigDecimal linkConfidence,
            double score,
            MatchedSignals matchedSignals,
            StaleFixInfo staleFixInfo,
            List<RetrievedChunk> retrievedChunks
    ) {
    }

    public record SearchResponse(
            ParsedStackTrace parsedTrace,
            List<SearchMatch> matches,
            boolean weakMatch,
            String statusMessage
    ) {
    }
}
