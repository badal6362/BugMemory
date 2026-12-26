package com.bugmemory.eval;

import com.bugmemory.eval.EvaluationModels.CitationCheckCase;
import com.bugmemory.eval.EvaluationModels.ComprehensiveEvaluationReport;
import com.bugmemory.eval.EvaluationModels.EvaluationCase;
import com.bugmemory.eval.EvaluationModels.EvaluationReport;
import com.bugmemory.eval.EvaluationModels.IndexedFixedBug;
import com.bugmemory.eval.EvaluationModels.ModeMetrics;
import com.bugmemory.eval.EvaluationModels.NegativeQueryCase;
import com.bugmemory.explain.ExplainModels.VerifiedExplanationResult;
import com.bugmemory.search.HybridSearchService;
import com.bugmemory.search.SearchModels.RetrievalMode;
import com.bugmemory.search.SearchModels.SearchMatch;
import com.bugmemory.search.SearchModels.SearchRequest;
import com.bugmemory.search.SearchModels.SearchResponse;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import com.bugmemory.verify.ExplanationVerifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Measures Top-1 and Top-3 retrieval accuracy on already-fixed bugs (excluding each test
 * bug's own {@code bug_record.id} and {@code fix.commit_sha}), negative "no match" precision,
 * citation-verification accuracy, and P50/P95 latency across retrieval modes.
 */
@Service
public class RetrievalEvaluationService {

    private static final List<RetrievalMode> MODES = List.of(
            RetrievalMode.SIGNATURE_ONLY,
            RetrievalMode.KEYWORD_ONLY,
            RetrievalMode.VECTOR_ONLY,
            RetrievalMode.HYBRID
    );

    private final HybridSearchService searchService;
    private final EvaluationRepository evaluationRepository;

    public RetrievalEvaluationService(
            HybridSearchService searchService,
            EvaluationRepository evaluationRepository
    ) {
        this.searchService = searchService;
        this.evaluationRepository = evaluationRepository;
    }

    public EvaluationReport evaluateDatabaseFixedBugs(String repositoryFullName) {
        TenantPrincipal principal = TenantContext.current()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context required"));
        List<IndexedFixedBug> rows = evaluationRepository.findEvaluatableFixedBugs(principal, repositoryFullName);

        Map<String, Long> signatureCounts = rows.stream()
                .collect(Collectors.groupingBy(IndexedFixedBug::traceSignature, Collectors.counting()));

        List<EvaluationCase> cases = rows.stream()
                .filter(row -> signatureCounts.getOrDefault(row.traceSignature(), 0L) >= 2L)
                .map(row -> new EvaluationCase(
                        row.bugRecordId(),
                        row.commitSha(),
                        row.repositoryFullName(),
                        buildQueryText(row),
                        row.traceSignature()
                ))
                .toList();

        return evaluateCases(cases, SearchMatch::traceSignature);
    }

    public EvaluationReport evaluateCases(
            List<EvaluationCase> cases,
            Function<SearchMatch, String> clusterExtractor
    ) {
        if (cases == null || cases.isEmpty()) {
            return new EvaluationReport(0, List.of(), "No evaluation cases available (need >= 2 fixed bugs per cluster).");
        }

        List<ModeMetrics> metrics = new ArrayList<>();
        for (RetrievalMode mode : MODES) {
            int top1Hits = 0;
            int top3Hits = 0;
            int selfLeaks = 0;

            for (EvaluationCase testCase : cases) {
                SearchResponse response = searchService.search(new SearchRequest(
                        testCase.queryStackTrace(),
                        testCase.repositoryFullName(),
                        mode,
                        testCase.bugRecordId(),
                        testCase.commitSha()
                ));

                List<SearchMatch> matches = response.matches();
                boolean leaked = matches.stream().anyMatch(m ->
                        m.bugRecordId() == testCase.bugRecordId()
                                || (testCase.commitSha() != null && testCase.commitSha().equals(m.commitSha()))
                );
                if (leaked) {
                    selfLeaks++;
                }

                if (!matches.isEmpty()
                        && testCase.expectedClusterId().equals(clusterExtractor.apply(matches.get(0)))) {
                    top1Hits++;
                }
                if (matches.stream().limit(3)
                        .anyMatch(m -> testCase.expectedClusterId().equals(clusterExtractor.apply(m)))) {
                    top3Hits++;
                }
            }

            int total = cases.size();
            metrics.add(new ModeMetrics(
                    mode,
                    total,
                    top1Hits,
                    top3Hits,
                    (double) top1Hits / total,
                    (double) top3Hits / total,
                    selfLeaks
            ));
        }

        return new EvaluationReport(cases.size(), metrics, formatMarkdownTable(cases.size(), metrics));
    }

    public ComprehensiveEvaluationReport evaluateComprehensive(
            List<EvaluationCase> positiveCases,
            Function<SearchMatch, String> clusterExtractor,
            List<NegativeQueryCase> negativeCases,
            List<CitationCheckCase> citationCases,
            ExplanationVerifier verifier,
            long tenantId
    ) {
        EvaluationReport baseReport = evaluateCases(positiveCases, clusterExtractor);

        List<Double> hybridLatenciesMs = new ArrayList<>();
        if (positiveCases != null) {
            for (EvaluationCase testCase : positiveCases) {
                long t0 = System.nanoTime();
                searchService.search(new SearchRequest(
                        testCase.queryStackTrace(),
                        testCase.repositoryFullName(),
                        RetrievalMode.HYBRID,
                        testCase.bugRecordId(),
                        testCase.commitSha()
                ));
                hybridLatenciesMs.add((System.nanoTime() - t0) / 1_000_000.0);
            }
        }

        int trueNoMatch = 0;
        int negTotal = negativeCases == null ? 0 : negativeCases.size();
        if (negativeCases != null) {
            for (NegativeQueryCase neg : negativeCases) {
                long t0 = System.nanoTime();
                SearchResponse resp = searchService.search(
                        new SearchRequest(neg.queryStackTrace(), neg.repositoryFullName())
                );
                hybridLatenciesMs.add((System.nanoTime() - t0) / 1_000_000.0);
                if (resp.weakMatch() || resp.matches().isEmpty()) {
                    trueNoMatch++;
                }
            }
        }

        int citationCorrect = 0;
        int citationTotal = citationCases == null ? 0 : citationCases.size();
        if (citationCases != null && verifier != null) {
            for (CitationCheckCase check : citationCases) {
                VerifiedExplanationResult res = verifier.verify(tenantId, check.match(), check.rawModelJson());
                if (res.verified() == check.expectedVerified()) {
                    citationCorrect++;
                }
            }
        }

        double noMatchPrecision = negTotal == 0 ? 1.0 : (double) trueNoMatch / negTotal;
        double citationAccuracy = citationTotal == 0 ? 1.0 : (double) citationCorrect / citationTotal;
        double p50 = percentile(hybridLatenciesMs, 50.0);
        double p95 = percentile(hybridLatenciesMs, 95.0);

        StringBuilder sb = new StringBuilder(baseReport.summaryTable());
        sb.append(String.format(Locale.US,
                "Negative \"No Match\" Precision: %d/%d (%.1f%%)%n",
                trueNoMatch, negTotal, noMatchPrecision * 100.0));
        sb.append(String.format(Locale.US,
                "Citation Verifier Gate Accuracy: %d/%d (%.1f%%)%n",
                citationCorrect, citationTotal, citationAccuracy * 100.0));
        sb.append(String.format(Locale.US,
                "Hybrid Latency: P50 = %.2f ms, P95 = %.2f ms%n",
                p50, p95));

        return new ComprehensiveEvaluationReport(
                baseReport,
                negTotal,
                trueNoMatch,
                noMatchPrecision,
                citationTotal,
                citationCorrect,
                citationAccuracy,
                p50,
                p95,
                sb.toString()
        );
    }

    private static double percentile(List<Double> values, double pct) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int idx = (int) Math.ceil((pct / 100.0) * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, idx)));
    }

    private static String buildQueryText(IndexedFixedBug row) {
        String body = row.bodyRedacted() == null ? "" : row.bodyRedacted().trim();
        if (!body.isEmpty()) {
            return body;
        }
        String title = row.titleRedacted() == null ? "" : row.titleRedacted().trim();
        String ex = row.exceptionType() == null ? "" : row.exceptionType().trim();
        return (ex + "\n" + title).trim();
    }

    private static String formatMarkdownTable(int datasetSize, List<ModeMetrics> metrics) {
        StringBuilder sb = new StringBuilder();
        sb.append("Evaluation Dataset Size: ").append(datasetSize).append(" fixed bug queries (self-excluded)\n");
        sb.append("| Mode | Top-1 Hits | Top-1 Accuracy | Top-3 Hits | Top-3 Accuracy | Self Leaks |\n");
        sb.append("|---|---:|---:|---:|---:|---:|\n");
        for (ModeMetrics m : metrics) {
            sb.append(String.format(Locale.US,
                    "| %s | %d/%d | %.1f%% | %d/%d | %.1f%% | %d |\n",
                    m.mode().name(),
                    m.top1Hits(), m.totalQueries(), m.top1Accuracy() * 100.0,
                    m.top3Hits(), m.totalQueries(), m.top3Accuracy() * 100.0,
                    m.selfLeakCount()
            ));
        }
        return sb.toString();
    }
}
