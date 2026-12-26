package com.bugmemory.search;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.observability.BugMemoryMetricsService;
import com.bugmemory.parse.ParsedStackTrace;
import com.bugmemory.parse.StackTraceParser;
import com.bugmemory.search.RerankerProvider.RerankCandidate;
import com.bugmemory.search.SearchModels.BugCandidateRow;
import com.bugmemory.search.SearchModels.MatchedSignals;
import com.bugmemory.search.SearchModels.RetrievalMode;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.SearchMatch;
import com.bugmemory.search.SearchModels.SearchRequest;
import com.bugmemory.search.SearchModels.SearchResponse;
import com.bugmemory.search.SearchModels.StaleFixInfo;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Synchronous 3-signal retrieval service combining trace-signature match,
 * PostgreSQL {@code tsvector} keyword search, and {@code pgvector} cosine
 * search
 * using Reciprocal Rank Fusion (RRF), optional reranking, signature
 * deduplication,
 * signal-quality gating, stale-fix detection, and capped feedback boosts.
 */
@Service
public class HybridSearchService {

    private static final int PER_SIGNAL_LIMIT = 20;
    private static final int MAX_TS_TERMS = 24;
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9_]{3,}");

    private static final Set<String> JAVA_BOILERPLATE_STOPWORDS = Set.of(
            "java", "javax", "jakarta", "lang", "util", "sql", "net", "nio", "file",
            "com", "org", "acme", "app", "service", "controller", "handler", "filter",
            "client", "manager", "impl", "main", "run", "get", "set", "execute", "test",
            "exception", "error", "throwable", "null", "failed", "cannot", "invoke",
            "because", "when", "with", "from", "that", "this", "line", "unknown", "source",
            "org.springframework", "springframework");

    private final StackTraceParser stackTraceParser;
    private final SearchStore searchStore;
    private final EmbeddingProvider embeddingProvider;
    private final StaleFixDetector staleFixDetector;
    private final AuditLogService auditLogService;
    private final BugMemoryProperties properties;
    private final Optional<RerankerProvider> rerankerProvider;
    private final Optional<BugMemoryMetricsService> metricsService;

    @Autowired
    public HybridSearchService(
            StackTraceParser stackTraceParser,
            SearchStore searchStore,
            EmbeddingProvider embeddingProvider,
            StaleFixDetector staleFixDetector,
            AuditLogService auditLogService,
            BugMemoryProperties properties,
            ObjectProvider<RerankerProvider> rerankerProvider,
            ObjectProvider<BugMemoryMetricsService> metricsService) {
        this(
                stackTraceParser,
                searchStore,
                embeddingProvider,
                staleFixDetector,
                auditLogService,
                properties,
                Optional.ofNullable(rerankerProvider.getIfAvailable()),
                Optional.ofNullable(metricsService.getIfAvailable()));
    }

    public HybridSearchService(
            StackTraceParser stackTraceParser,
            SearchStore searchStore,
            EmbeddingProvider embeddingProvider,
            StaleFixDetector staleFixDetector,
            AuditLogService auditLogService,
            BugMemoryProperties properties) {
        this(
                stackTraceParser,
                searchStore,
                embeddingProvider,
                staleFixDetector,
                auditLogService,
                properties,
                Optional.empty(),
                Optional.empty());
    }

    public HybridSearchService(
            StackTraceParser stackTraceParser,
            SearchStore searchStore,
            EmbeddingProvider embeddingProvider,
            StaleFixDetector staleFixDetector,
            AuditLogService auditLogService,
            BugMemoryProperties properties,
            Optional<RerankerProvider> rerankerProvider,
            Optional<BugMemoryMetricsService> metricsService) {
        this.stackTraceParser = stackTraceParser;
        this.searchStore = searchStore;
        this.embeddingProvider = embeddingProvider;
        this.staleFixDetector = staleFixDetector;
        this.auditLogService = auditLogService;
        this.properties = properties;
        this.rerankerProvider = rerankerProvider;
        this.metricsService = metricsService;
    }

    public SearchResponse search(SearchRequest request) {
        long startTotal = System.nanoTime();
        TenantPrincipal principal = TenantContext.current()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context required for search"));

        long tParse = System.nanoTime();
        ParsedStackTrace parsed = stackTraceParser.parseAndValidate(request == null ? null : request.rawStackTrace());
        recordStage("parse", tParse);

        RetrievalMode mode = request.effectiveMode();
        String repoFilter = (request.repositoryFullName() == null || request.repositoryFullName().isBlank())
                ? null
                : request.repositoryFullName().trim();

        long tSig = System.nanoTime();
        List<BugCandidateRow> sigRows = (mode == RetrievalMode.HYBRID || mode == RetrievalMode.SIGNATURE_ONLY)
                ? searchStore.findBySignature(principal, repoFilter, parsed.traceSignature(),
                        parsed.primaryExceptionSimple(), PER_SIGNAL_LIMIT,
                        request.excludeBugRecordId(), request.excludeCommitSha())
                : List.of();
        recordStage("signature", tSig);

        long tKw = System.nanoTime();
        String tsQuery = buildOrTsQuery(parsed.searchQueryText());
        List<BugCandidateRow> kwRows = (mode == RetrievalMode.HYBRID || mode == RetrievalMode.KEYWORD_ONLY)
                ? searchStore.findByKeyword(principal, repoFilter, tsQuery, PER_SIGNAL_LIMIT,
                        request.excludeBugRecordId(), request.excludeCommitSha())
                : List.of();
        recordStage("keyword", tKw);

        long tVec = System.nanoTime();
        List<BugCandidateRow> vecRows = List.of();
        if ((mode == RetrievalMode.HYBRID || mode == RetrievalMode.VECTOR_ONLY)
                && embeddingProvider.isEnabled() && !parsed.searchQueryText().isBlank()) {
            float[] queryEmbedding = embeddingProvider.embed(parsed.searchQueryText()).orElse(null);
            if (queryEmbedding != null) {
                vecRows = searchStore.findByVector(principal, repoFilter, queryEmbedding, PER_SIGNAL_LIMIT,
                        request.excludeBugRecordId(), request.excludeCommitSha());
            }
        }
        recordStage("vector", tVec);

        Map<Long, CandidateAccumulator> byBug = new LinkedHashMap<>();
        accumulateSignal(byBug, sigRows, SignalType.SIGNATURE, parsed.traceSignature());
        accumulateSignal(byBug, kwRows, SignalType.KEYWORD, parsed.traceSignature());
        accumulateSignal(byBug, vecRows, SignalType.VECTOR, parsed.traceSignature());

        if (byBug.isEmpty()) {
            auditLogService.record(principal.tenantId(), principal.username(), "SEARCH", "REPO",
                    repoFilter == null ? "ALL" : repoFilter, "NO_MATCH", "mode=" + mode);
            metricsService.ifPresent(m -> m.recordSearchOutcome(true, System.nanoTime() - startTotal));
            return new SearchResponse(parsed, List.of(), true, "No similar bug found");
        }

        Map<Long, long[]> feedbackCounts = searchStore.findFeedbackCounts(
                principal.tenantId(), new ArrayList<>(byBug.keySet()));

        int k = Math.max(1, properties.search().rrfK());
        double sigW = properties.search().signatureWeight();
        double kwW = properties.search().keywordWeight();
        double vecW = properties.search().vectorWeight();
        double maxBoost = properties.search().maxFeedbackBoost();

        List<ScoredBug> scored = new ArrayList<>();
        for (CandidateAccumulator acc : byBug.values()) {
            double rrf = 0.0;
            if (acc.signatureRank != null) {
                double factor = acc.exactSignatureMatch ? sigW : (sigW * 0.5);
                rrf += factor / (k + acc.signatureRank);
            }
            if (acc.keywordRank != null) {
                rrf += kwW / (k + acc.keywordRank);
            }
            if (acc.vectorRank != null) {
                rrf += vecW / (k + acc.vectorRank);
            }

            long[] fb = feedbackCounts.getOrDefault(acc.row.bugRecordId(), new long[] { 0L, 0L });
            double feedbackBoost = computeCappedFeedbackBoost(fb[0], fb[1], maxBoost);
            double total = Math.max(0.0, rrf + feedbackBoost);
            scored.add(new ScoredBug(acc, total, rrf, feedbackBoost));
        }

        long tRerank = System.nanoTime();
        if (mode == RetrievalMode.HYBRID && rerankerProvider.isPresent() && rerankerProvider.get().isEnabled()) {
            List<RerankCandidate> rerankInputs = scored.stream()
                    .map(s -> new RerankCandidate(
                            s.acc.row.bugRecordId(),
                            s.acc.row.titleRedacted(),
                            s.acc.row.commitMessageRedacted(),
                            s.acc.row.traceSignature(),
                            s.rrfScore))
                    .toList();
            Map<Long, Double> adj = rerankerProvider.get().scoreAdjustments(parsed, rerankInputs);
            if (!adj.isEmpty()) {
                scored = scored.stream()
                        .map(s -> {
                            double bonus = adj.getOrDefault(s.acc.row.bugRecordId(), 0.0);
                            return new ScoredBug(s.acc, s.totalScore + bonus, s.rrfScore, s.feedbackBoost);
                        })
                        .collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
            }
        }
        recordStage("rerank", tRerank);

        scored.sort(Comparator.comparingDouble(ScoredBug::totalScore).reversed()
                .thenComparingLong(s -> s.acc.row.bugRecordId()));

        // Deduplicate by traceSignature (keeping highest-scoring bug per distinct
        // signature)
        List<ScoredBug> deduped = new ArrayList<>();
        Set<String> seenSignatures = new LinkedHashSet<>();
        for (ScoredBug sb : scored) {
            String sig = sb.acc.row.traceSignature();
            String dedupeKey = (sig != null && !sig.isBlank())
                    ? sig
                    : ("bug#" + sb.acc.row.bugRecordId());
            if (seenSignatures.add(dedupeKey)) {
                deduped.add(sb);
            }
        }

        double minThreshold = effectiveThreshold(mode);
        int topK = Math.max(1, properties.search().topK());

        List<SearchMatch> matches = new ArrayList<>();
        for (ScoredBug sb : deduped) {
            if (sb.totalScore < minThreshold || !passesEvidenceQualityGate(mode, sb.acc)) {
                continue;
            }
            if (matches.size() >= topK) {
                break;
            }
            BugCandidateRow row = sb.acc.row;
            List<RetrievedChunk> chunks = searchStore.findChunksForBugRecord(principal.tenantId(), row.bugRecordId());
            if (chunks.isEmpty() && row.chunkId() > 0) {
                chunks = List.of(new RetrievedChunk(row.chunkId(), row.chunkType(), row.chunkContentRedacted()));
            }
            StaleFixInfo staleInfo = staleFixDetector.detect(principal.tenantId(), row);

            matches.add(new SearchMatch(
                    row.bugRecordId(),
                    row.repoId(),
                    row.repositoryFullName(),
                    row.githubNumber(),
                    row.titleRedacted(),
                    row.traceSignature(),
                    row.fixId(),
                    row.commitSha(),
                    row.commitUrl(),
                    row.commitMessageRedacted(),
                    row.changedFiles(),
                    row.diffRedacted(),
                    row.linkConfidence(),
                    round4(sb.totalScore),
                    new MatchedSignals(
                            sb.acc.signatureRank,
                            sb.acc.keywordRank,
                            sb.acc.vectorRank,
                            round4(sb.rrfScore),
                            round4(sb.feedbackBoost),
                            sb.acc.exactSignatureMatch),
                    staleInfo,
                    chunks));
        }

        boolean weakMatch = matches.isEmpty();
        String status = weakMatch ? "No similar bug found" : "Matches found";
        auditLogService.record(principal.tenantId(), principal.username(), "SEARCH", "REPO",
                repoFilter == null ? "ALL" : repoFilter, weakMatch ? "WEAK_MATCH" : "HIT",
                "mode=" + mode + " hits=" + matches.size());
        metricsService.ifPresent(m -> m.recordSearchOutcome(weakMatch, System.nanoTime() - startTotal));

        return new SearchResponse(parsed, matches, weakMatch, status);
    }

    /**
     * Prevents spurious rank-1 weak single-signal hits in HYBRID mode when no
     * signature matches
     * and both lexical and vector similarity scores are below meaningful baselines.
     */
    private static boolean passesEvidenceQualityGate(RetrievalMode mode, CandidateAccumulator acc) {
        if (mode != RetrievalMode.HYBRID) {
            return true;
        }
        if (acc.signatureRank != null) {
            return true;
        }
        boolean strongKeyword = acc.keywordRank != null && acc.keywordScore >= 0.40;
        boolean strongVector = acc.vectorRank != null && acc.vectorScore >= 0.58;
        return strongKeyword || strongVector;
    }

    private void recordStage(String stage, long startedNanos) {
        long elapsed = System.nanoTime() - startedNanos;
        metricsService.ifPresent(m -> m.recordStageLatency(stage, elapsed));
    }

    private double effectiveThreshold(RetrievalMode mode) {
        double configured = properties.search().minRrfScore();
        if (mode == RetrievalMode.HYBRID) {
            return configured;
        }
        return Math.min(configured, 0.005);
    }

    private enum SignalType {
        SIGNATURE, KEYWORD, VECTOR
    }

    private static final class CandidateAccumulator {
        final BugCandidateRow row;
        Integer signatureRank;
        Integer keywordRank;
        Integer vectorRank;
        double signatureScore;
        double keywordScore;
        double vectorScore;
        boolean exactSignatureMatch;

        CandidateAccumulator(BugCandidateRow row) {
            this.row = row;
        }
    }

    private record ScoredBug(CandidateAccumulator acc, double totalScore, double rrfScore, double feedbackBoost) {
    }

    private static void accumulateSignal(
            Map<Long, CandidateAccumulator> byBug,
            List<BugCandidateRow> rows,
            SignalType signal,
            String querySignature) {
        int distinctRank = 0;
        Set<Long> seenInSignal = new LinkedHashSet<>();
        for (BugCandidateRow row : rows) {
            if (!seenInSignal.add(row.bugRecordId())) {
                continue;
            }
            distinctRank++;
            CandidateAccumulator acc = byBug.computeIfAbsent(row.bugRecordId(), k -> new CandidateAccumulator(row));
            switch (signal) {
                case SIGNATURE -> {
                    acc.signatureRank = distinctRank;
                    acc.signatureScore = row.signalScore();
                    if (querySignature != null && !querySignature.isBlank()
                            && querySignature.equals(row.traceSignature())) {
                        acc.exactSignatureMatch = true;
                    }
                }
                case KEYWORD -> {
                    acc.keywordRank = distinctRank;
                    acc.keywordScore = row.signalScore();
                }
                case VECTOR -> {
                    acc.vectorRank = distinctRank;
                    acc.vectorScore = row.signalScore();
                }
            }
        }
    }

    static double computeCappedFeedbackBoost(long helpfulCount, long notHelpfulCount, double maxBoost) {
        long total = helpfulCount + notHelpfulCount;
        if (total <= 0 || maxBoost <= 0.0) {
            return 0.0;
        }
        double smoothed = (double) (helpfulCount - notHelpfulCount) / (total + 3.0);
        return Math.max(-maxBoost, Math.min(maxBoost, maxBoost * smoothed));
    }

    static String buildOrTsQuery(String queryText) {
        if (queryText == null || queryText.isBlank()) {
            return "";
        }
        Set<String> terms = new LinkedHashSet<>();
        Matcher m = TOKEN_PATTERN.matcher(queryText);
        while (m.find() && terms.size() < MAX_TS_TERMS) {
            String token = m.group();
            if (!JAVA_BOILERPLATE_STOPWORDS.contains(token.toLowerCase(Locale.ROOT))) {
                terms.add(token);
            }
        }
        return String.join(" | ", terms);
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
