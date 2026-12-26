package com.bugmemory.eval;

import com.bugmemory.search.SearchModels.RetrievalMode;
import com.bugmemory.search.SearchModels.SearchMatch;
import java.util.List;

public final class EvaluationModels {

    private EvaluationModels() {
    }

    public record EvaluationCase(
            long bugRecordId,
            String commitSha,
            String repositoryFullName,
            String queryStackTrace,
            String expectedClusterId
    ) {
    }

    public record NegativeQueryCase(
            String repositoryFullName,
            String queryStackTrace,
            String label
    ) {
    }

    public record CitationCheckCase(
            SearchMatch match,
            String rawModelJson,
            boolean expectedVerified
    ) {
    }

    public record IndexedFixedBug(
            long bugRecordId,
            long repoId,
            String repositoryFullName,
            String traceSignature,
            String exceptionType,
            String titleRedacted,
            String bodyRedacted,
            String commitSha
    ) {
    }

    public record ModeMetrics(
            RetrievalMode mode,
            int totalQueries,
            int top1Hits,
            int top3Hits,
            double top1Accuracy,
            double top3Accuracy,
            int selfLeakCount
    ) {
    }

    public record EvaluationReport(
            int datasetSize,
            List<ModeMetrics> metrics,
            String summaryTable
    ) {
    }

    public record ComprehensiveEvaluationReport(
            EvaluationReport retrievalReport,
            int negativeQueryCount,
            int trueNoMatchCount,
            double noMatchPrecision,
            int citationCheckCount,
            int citationGateCorrectCount,
            double citationGateAccuracy,
            double p50LatencyMs,
            double p95LatencyMs,
            String fullReportMarkdown
    ) {
    }
}
