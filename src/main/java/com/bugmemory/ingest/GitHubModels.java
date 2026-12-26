package com.bugmemory.ingest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class GitHubModels {

    private GitHubModels() {
    }

    public record PaginatedResult<T>(
            List<T> items,
            String etag,
            boolean notModified
    ) {
    }

    public record GitHubIssueDto(
            int number,
            String title,
            String body,
            String state,
            String htmlUrl,
            Instant updatedAt
    ) {
    }

    public record GitHubPullRequestDto(
            int number,
            String title,
            String body,
            String state,
            Instant mergedAt,
            String mergeCommitSha,
            String htmlUrl,
            Instant updatedAt
    ) {
    }

    public record GitHubCommitDto(
            String sha,
            String message,
            String diff,
            List<String> changedFiles,
            String htmlUrl,
            Instant committedAt
    ) {
    }

    public record TimelineEventDto(
            String event,
            String commitId,
            Integer sourcePrNumber,
            String sourceRepoFullName,
            Boolean sourcePrMerged,
            String sourcePrMergeCommitSha
    ) {
    }

    public enum LinkSource {
        ISSUE_TIMELINE_CLOSED(new BigDecimal("1.00")),
        ISSUE_TIMELINE_PR_CROSS_REF(new BigDecimal("0.95")),
        PR_CLOSING_KEYWORD(new BigDecimal("0.90")),
        COMMIT_CLOSING_KEYWORD(new BigDecimal("0.90"));

        private final BigDecimal confidence;

        LinkSource(BigDecimal confidence) {
            this.confidence = confidence;
        }

        public BigDecimal confidence() {
            return confidence;
        }
    }

    public record FixLinkCandidate(
            int issueNumber,
            Integer prNumber,
            String commitSha,
            String commitUrl,
            LinkSource linkSource,
            BigDecimal linkConfidence,
            String evidenceRef
    ) {
    }

    public record IngestionJobSummary(
            long jobId,
            long tenantId,
            long repoId,
            String repoFullName,
            String status,
            int recordsProcessed,
            String errorRedacted
    ) {
    }
}
