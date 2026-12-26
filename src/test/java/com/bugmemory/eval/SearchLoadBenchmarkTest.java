package com.bugmemory.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.observability.BugMemoryMetricsService;
import com.bugmemory.parse.NoiseStripper;
import com.bugmemory.parse.StackTraceParser;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.EmbeddingProvider;
import com.bugmemory.search.HybridSearchService;
import com.bugmemory.search.LexicalOverlapRerankerProvider;
import com.bugmemory.search.SearchModels.BugCandidateRow;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.SearchRequest;
import com.bugmemory.search.SearchModels.SearchResponse;
import com.bugmemory.search.SearchStore;
import com.bugmemory.search.StaleFixDetector;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/**
 * Concurrent load benchmark verifying P95 retrieval latency stays well under 2 seconds
 * and Micrometer stage timers + weak-match counters capture real telemetry cleanly.
 */
class SearchLoadBenchmarkTest {

    @Test
    void handles200ConcurrentSearchesUnder2SecondsP95WithObservabilityMetrics() throws Exception {
        RedactionService redaction = new RedactionService();
        StackTraceParser parser = new StackTraceParser(new NoiseStripper(), redaction, 32768);
        EmbeddingProvider embedding = text -> Optional.of(
                text != null && text.contains("PricingService")
                        ? new float[]{1.0f, 0.0f, 0.0f}
                        : new float[]{0.0f, 0.0f, 1.0f}
        );
        BugMemoryMetricsService metrics = new BugMemoryMetricsService(new SimpleMeterRegistry());

        BugCandidateRow sample = new BugCandidateRow(
                42L, 1L, "acme/pay", 42, "NPE on discount rule",
                "NullPointerException in PricingService.applyDiscount",
                "NullPointerException", "NullPointerException|PricingService.applyDiscount",
                100L, "abcdef12", "https://github.com/acme/pay/commit/abcdef12",
                "Guard null rule", List.of("PricingService.java"), "+if (rule == null) return;",
                new BigDecimal("0.96"), Instant.parse("2026-01-10T00:00:00Z"),
                501L, "FIX_DIFF", "+if (rule == null) return;", 1.0
        );

        SearchStore store = new SearchStore() {
            @Override
            public List<BugCandidateRow> findBySignature(TenantPrincipal p, String r, String sig, String ex,
                    int l, Long ex1, String ex2) {
                return sig != null && sig.contains("PricingService") ? List.of(sample) : List.of();
            }

            @Override
            public List<BugCandidateRow> findByKeyword(TenantPrincipal p, String r, String q,
                    int l, Long ex1, String ex2) {
                return q.contains("PricingService") ? List.of(sample) : List.of();
            }

            @Override
            public List<BugCandidateRow> findByVector(TenantPrincipal p, String r, float[] v,
                    int l, Long ex1, String ex2) {
                return v != null && v[0] > 0.5f ? List.of(sample) : List.of();
            }

            @Override
            public List<RetrievedChunk> findChunksForBugRecord(long t, long b) {
                return List.of(new RetrievedChunk(501L, "FIX_DIFF", "+if (rule == null) return;"));
            }

            @Override
            public Map<Long, long[]> findFeedbackCounts(long t, List<Long> ids) {
                return Map.of();
            }

            @Override
            public int countNewerCommitsTouchingFiles(long t, long r, Instant c, List<String> f) {
                return 0;
            }
        };

        BugMemoryProperties props = new BugMemoryProperties(
                new BugMemoryProperties.GitHubProperties("https://api.github.com",
                        List.of("api.github.com"), "", "", 10, 16000, 12000),
                new BugMemoryProperties.SearchProperties(3, 60, 0.015, 1.4, 1.0, 1.0, 0.008, true),
                new BugMemoryProperties.AiProperties(50000, 3500, 500, 1536),
                new BugMemoryProperties.SecurityProperties("", "admin", "", "", 120, 32768, false)
        );

        HybridSearchService service = new HybridSearchService(
                parser, store, embedding, new StaleFixDetector(store),
                mock(AuditLogService.class), props,
                Optional.of(new LexicalOverlapRerankerProvider(props)),
                Optional.of(metrics)
        );

        int totalRequests = 200;
        List<Double> latenciesMs = Collections.synchronizedList(new ArrayList<>(totalRequests));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<SearchResponse>> tasks = new ArrayList<>();
            for (int i = 0; i < totalRequests; i++) {
                final boolean hitQuery = (i % 5 != 0);
                tasks.add(() -> TenantContext.runAs(new TenantPrincipal(1L, 10L, "loadtest", "USER"), () -> {
                    long t0 = System.nanoTime();
                    String trace = hitQuery
                            ? "java.lang.NullPointerException\n\tat com.acme.PricingService.applyDiscount(PricingService.java:42)"
                            : "java.net.UnknownHostException\n\tat com.acme.Dns.lookup(Dns.java:11)";
                    SearchResponse resp = service.search(new SearchRequest(trace, null));
                    latenciesMs.add((System.nanoTime() - t0) / 1_000_000.0);
                    return resp;
                }));
            }
            List<Future<SearchResponse>> futures = pool.invokeAll(tasks);
            for (Future<SearchResponse> f : futures) {
                assertThat(f.get()).isNotNull();
            }
        } finally {
            pool.shutdownNow();
        }

        Collections.sort(latenciesMs);
        double p50 = latenciesMs.get(latenciesMs.size() / 2);
        double p95 = latenciesMs.get((int) (latenciesMs.size() * 0.95) - 1);
        var snap = metrics.snapshot();

        System.out.printf(Locale.US,
                "Load Benchmark (n=%d, 8 threads): P50=%.2f ms, P95=%.2f ms, mean=%.2f ms, weakMatches=%d%n",
                totalRequests, p50, p95, snap.searchMeanMs(), snap.weakMatchCount());

        assertThat(p95).isLessThan(2000.0);
        assertThat(snap.searchCount()).isEqualTo(totalRequests);
        assertThat(snap.weakMatchCount()).isEqualTo(40);
    }
}
