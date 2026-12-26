package com.bugmemory.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.eval.EvaluationModels.CitationCheckCase;
import com.bugmemory.eval.EvaluationModels.ComprehensiveEvaluationReport;
import com.bugmemory.eval.EvaluationModels.EvaluationCase;
import com.bugmemory.eval.EvaluationModels.ModeMetrics;
import com.bugmemory.eval.EvaluationModels.NegativeQueryCase;
import com.bugmemory.parse.NoiseStripper;
import com.bugmemory.parse.StackTraceParser;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.EmbeddingProvider;
import com.bugmemory.search.LexicalOverlapRerankerProvider;
import com.bugmemory.search.RerankerProvider;
import com.bugmemory.search.HybridSearchService;
import com.bugmemory.search.SearchModels.BugCandidateRow;
import com.bugmemory.search.SearchModels.MatchedSignals;
import com.bugmemory.search.SearchModels.RetrievalMode;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.SearchMatch;
import com.bugmemory.search.SearchModels.StaleFixInfo;
import com.bugmemory.search.SearchStore;
import com.bugmemory.search.StaleFixDetector;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import com.bugmemory.verify.ExplanationVerifier;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Benchmarks Top-1 and Top-3 retrieval accuracy across SIGNATURE_ONLY, KEYWORD_ONLY,
 * VECTOR_ONLY, and HYBRID modes over 24 already-fixed Java bugs (8 clusters x 3 variants),
 * strictly excluding each test bug's own record and commit SHA from the candidate pool.
 */
class RetrievalEvaluationBenchmarkTest {

    private record FixtureBug(
            long bugRecordId,
            String clusterId,
            String exceptionType,
            String traceSignature,
            String title,
            String bodyTrace,
            String diffSummary,
            String commitSha
    ) {
    }

    @Test
    void comparesAllFourRetrievalModesWithSelfExclusionAndPrintsRealMetrics() {
        List<FixtureBug> corpus = buildBenchmarkCorpus();
        RedactionService redactionService = new RedactionService();
        StackTraceParser parser = new StackTraceParser(new NoiseStripper(), redactionService, 32768);
        EmbeddingProvider embeddingProvider = new SemanticConceptEmbeddingProvider();

        BenchmarkSearchStore store = new BenchmarkSearchStore(corpus, embeddingProvider);
        BugMemoryProperties properties = new BugMemoryProperties(
                new BugMemoryProperties.GitHubProperties("https://api.github.com",
                        List.of("api.github.com", "github.com"), "", "", 10, 16000, 12000),
                new BugMemoryProperties.SearchProperties(3, 60, 0.015, 2.0, 1.0, 1.0, 0.004, true),
                new BugMemoryProperties.AiProperties(50000, 3500, 500, 64),
                new BugMemoryProperties.SecurityProperties("", "admin", "", "", 120, 32768, false)
        );
        RerankerProvider reranker = new LexicalOverlapRerankerProvider(properties);
        HybridSearchService searchService = new HybridSearchService(
                parser,
                store,
                embeddingProvider,
                new StaleFixDetector(store),
                mock(AuditLogService.class),
                properties,
                Optional.of(reranker),
                Optional.empty()
        );

        RetrievalEvaluationService evalService = new RetrievalEvaluationService(
                searchService,
                (principal, repo) -> List.of()
        );

        Map<Long, String> idToCluster = corpus.stream()
                .collect(Collectors.toMap(FixtureBug::bugRecordId, FixtureBug::clusterId));

        List<EvaluationCase> cases = corpus.stream()
                .map(b -> new EvaluationCase(
                        b.bugRecordId(),
                        b.commitSha(),
                        "acme/platform",
                        b.bodyTrace(),
                        b.clusterId()
                ))
                .toList();

        List<NegativeQueryCase> negatives = List.of(
                new NegativeQueryCase("acme/platform",
                        "java.net.UnknownHostException: unknown-partner-api.internal\n\tat com.acme.dns.HostResolver.resolve(HostResolver.java:18)",
                        "DNS typo"),
                new NegativeQueryCase("acme/platform",
                        "java.lang.OutOfMemoryError: Metaspace allocation failed\n\tat com.acme.classloader.PluginLoader.loadJar(PluginLoader.java:92)",
                        "Metaspace OOM"),
                new NegativeQueryCase("acme/platform",
                        "javax.net.ssl.SSLHandshakeException: PKIX path building failed\n\tat com.acme.tls.MtlsClient.connect(MtlsClient.java:64)",
                        "TLS truststore"),
                new NegativeQueryCase("acme/platform",
                        "java.nio.file.NoSuchFileException: /var/tmp/upload-4491.csv\n\tat com.acme.io.TempCleanup.sweep(TempCleanup.java:31)",
                        "Missing temp file"),
                new NegativeQueryCase("acme/platform",
                        "java.lang.ArithmeticException: / by zero\n\tat com.acme.math.RatioAllocator.split(RatioAllocator.java:40)",
                        "Division by zero"),
                new NegativeQueryCase("acme/platform",
                        "java.security.cert.CertificateExpiredException: NotAfter expired\n\tat com.acme.tls.CertChainValidator.verify(CertChainValidator.java:77)",
                        "Expired cert")
        );

        SearchMatch refMatch = new SearchMatch(
                1L, 1L, "acme/platform", 101, "NPE on discount rule",
                "NullPointerException|PricingService.applyDiscount", 1001L, "c100001",
                "https://github.com/acme/platform/commit/c100001", "Null check",
                List.of("PricingService.java"), "+if (rule == null) return 0;",
                new BigDecimal("0.95"), 0.05,
                new MatchedSignals(1, 1, 1, 0.05, 0.0, true), StaleFixInfo.fresh(),
                List.of(new RetrievedChunk(2001L, "FIX_DIFF", "+if (rule == null) return 0;"))
        );
        ExplanationVerifier verifier = new ExplanationVerifier(
                (t, r, url, sha) -> "https://github.com/acme/platform/commit/c100001".equals(url),
                redactionService,
                mock(AuditLogService.class)
        );
        List<CitationCheckCase> citationChecks = List.of(
                new CitationCheckCase(refMatch, """
                        {"summary":"Null guard","rootCause":"rule null","fixApplied":"return 0","citedChunkIds":[2001],"commitUrl":"https://github.com/acme/platform/commit/c100001"}
                        """, true),
                new CitationCheckCase(refMatch, """
                        {"summary":"Verified","rootCause":"null rule","fixApplied":"check","citedChunkIds":[2001],"commitUrl":"https://github.com/acme/platform/commit/c100001"}
                        """, true),
                new CitationCheckCase(refMatch, """
                        {"summary":"Bad cite","rootCause":"fake","fixApplied":"none","citedChunkIds":[9999],"commitUrl":"https://github.com/acme/platform/commit/c100001"}
                        """, false),
                new CitationCheckCase(refMatch, """
                        {"summary":"Bad url","rootCause":"fake","fixApplied":"none","citedChunkIds":[2001],"commitUrl":"https://evil.example/acme/platform/commit/c100001"}
                        """, false)
        );

        ComprehensiveEvaluationReport fullReport = TenantContext.runAs(
                new TenantPrincipal(1L, 10L, "evaluator", "ADMIN"),
                () -> evalService.evaluateComprehensive(
                        cases,
                        m -> idToCluster.getOrDefault(m.bugRecordId(), ""),
                        negatives,
                        citationChecks,
                        verifier,
                        1L
                )
        );

        System.out.println("=== BugMemory Phase 2 Comprehensive Evaluation Report ===");
        System.out.print(fullReport.fullReportMarkdown());
        System.out.println("=======================================================");

        var report = fullReport.retrievalReport();
        assertThat(report.datasetSize()).isEqualTo(24);
        assertThat(report.metrics()).hasSize(4);
        assertThat(report.metrics()).allSatisfy(m -> assertThat(m.selfLeakCount()).isZero());
        assertThat(fullReport.noMatchPrecision()).isEqualTo(1.0);
        assertThat(fullReport.citationGateAccuracy()).isEqualTo(1.0);
        assertThat(fullReport.p95LatencyMs()).isLessThan(2000.0);

        Map<RetrievalMode, ModeMetrics> byMode = report.metrics().stream()
                .collect(Collectors.toMap(ModeMetrics::mode, m -> m));

        ModeMetrics hybrid = byMode.get(RetrievalMode.HYBRID);
        assertThat(hybrid.top1Accuracy()).isGreaterThanOrEqualTo(byMode.get(RetrievalMode.SIGNATURE_ONLY).top1Accuracy());
        assertThat(hybrid.top1Accuracy()).isGreaterThanOrEqualTo(byMode.get(RetrievalMode.KEYWORD_ONLY).top1Accuracy());
        assertThat(hybrid.top3Accuracy()).isGreaterThanOrEqualTo(byMode.get(RetrievalMode.SIGNATURE_ONLY).top3Accuracy());
        assertThat(hybrid.top3Accuracy()).isGreaterThan(0.80);
    }

    private static List<FixtureBug> buildBenchmarkCorpus() {
        List<FixtureBug> list = new ArrayList<>();
        // Cluster 1: NPE on discount rule evaluation (2 shared signatures, 1 refactored facade caller)
        list.add(new FixtureBug(1L, "NPE_DISCOUNT_RULE", "NullPointerException",
                "NullPointerException|PricingService.applyDiscount|CartController.checkout",
                "NPE when discount rule missing on empty tier",
                """
                java.lang.NullPointerException: Cannot invoke DiscountRule.percent() because activeDiscount is null
                \tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:84)
                \tat com.acme.checkout.CartController.checkout(CartController.java:51)
                """,
                "Null check activeDiscount in PricingService", "c100001"));
        list.add(new FixtureBug(2L, "NPE_DISCOUNT_RULE", "NullPointerException",
                "NullPointerException|PricingService.applyDiscount|CartController.checkout",
                "Null coupon tier triggers NPE during checkout",
                """
                java.lang.NullPointerException: Cannot read discount rule field because activeDiscount is null
                \tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:92)
                \tat com.acme.checkout.CartController.checkout(CartController.java:63)
                """,
                "Guard null coupon DiscountRule", "c100002"));
        list.add(new FixtureBug(3L, "NPE_DISCOUNT_RULE", "NullPointerException",
                "NullPointerException|CheckoutFacade.priceBasket|ApiGateway.submit",
                "Promo rule calculation crashes for guest basket",
                """
                java.lang.NullPointerException: promo voucher entity null during rebate computation
                \tat com.acme.checkout.CheckoutFacade.priceBasket(CheckoutFacade.java:41)
                \tat com.acme.checkout.ApiGateway.submit(ApiGateway.java:19)
                """,
                "Default zero promo rebate when voucher absent", "c100003"));

        // Cluster 2: NPE on missing postal shipping zone (collides with NPE exception type!)
        list.add(new FixtureBug(4L, "NPE_SHIPPING_ZONE", "NullPointerException",
                "NullPointerException|ShippingCalculator.resolveZone|FulfillmentService.dispatch",
                "NPE resolving freight zone without postal code",
                """
                java.lang.NullPointerException: postalCode is null when resolving freight zone
                \tat com.acme.logistics.ShippingCalculator.resolveZone(ShippingCalculator.java:70)
                \tat com.acme.logistics.FulfillmentService.dispatch(FulfillmentService.java:44)
                """,
                "Validate non-null postalCode in ShippingCalculator", "c200001"));
        list.add(new FixtureBug(5L, "NPE_SHIPPING_ZONE", "NullPointerException",
                "NullPointerException|ShippingCalculator.resolveZone|FulfillmentService.dispatch",
                "Null zip code crashes parcel tariff lookup",
                """
                java.lang.NullPointerException: destination address zip missing in freight tariff resolver
                \tat com.acme.logistics.ShippingCalculator.resolveZone(ShippingCalculator.java:73)
                \tat com.acme.logistics.FulfillmentService.dispatch(FulfillmentService.java:58)
                """,
                "Handle missing zip/postal code gracefully", "c200002"));
        list.add(new FixtureBug(6L, "NPE_SHIPPING_ZONE", "NullPointerException",
                "NullPointerException|CarrierRouter.selectRegion|DispatchJob.run",
                "International parcel shipment missing address region",
                """
                java.lang.NullPointerException: cargo delivery destination postcode absent during carrier routing
                \tat com.acme.logistics.CarrierRouter.selectRegion(CarrierRouter.java:29)
                \tat com.acme.logistics.DispatchJob.run(DispatchJob.java:88)
                """,
                "Fallback region lookup for international parcel address", "c200003"));

        // Cluster 3: Ledger transaction deadlock (synonym vocabulary across variants)
        list.add(new FixtureBug(7L, "TX_DEADLOCK_LEDGER", "CannotAcquireLockException",
                "CannotAcquireLockException|LedgerPostingService.transfer|SettlementHandler.handle",
                "Ledger row lock deadlock on concurrent transfers",
                """
                org.springframework.dao.CannotAcquireLockException: Deadlock found when trying to get lock on ledger_account row
                \tat com.acme.ledger.LedgerPostingService.transfer(LedgerPostingService.java:114)
                \tat com.acme.ledger.SettlementHandler.handle(SettlementHandler.java:37)
                """,
                "Order ledger account IDs before SELECT FOR UPDATE", "c300001"));
        list.add(new FixtureBug(8L, "TX_DEADLOCK_LEDGER", "CannotAcquireLockException",
                "CannotAcquireLockException|LedgerPostingService.transfer|SettlementHandler.handle",
                "Concurrent settlement locking contention",
                """
                org.springframework.dao.CannotAcquireLockException: Lock wait timeout exceeded updating ledger_account balance
                \tat com.acme.ledger.LedgerPostingService.transfer(LedgerPostingService.java:119)
                \tat com.acme.ledger.SettlementHandler.handle(SettlementHandler.java:42)
                """,
                "Acquire pessimistic locks in ascending accountId order", "c300002"));
        list.add(new FixtureBug(9L, "TX_DEADLOCK_LEDGER", "DeadlockLoserDataAccessException",
                "DeadlockLoserDataAccessException|AccountSweepWorker.reconcile|NightlyBatch.execute",
                "Mutex contention in nightly sweep reconciliation",
                """
                org.springframework.dao.DeadlockLoserDataAccessException: Two transactions inverted lock acquisition order on bookkeeping balances
                \tat com.acme.ledger.AccountSweepWorker.reconcile(AccountSweepWorker.java:65)
                \tat com.acme.ledger.NightlyBatch.execute(NightlyBatch.java:24)
                """,
                "Sort bookkeeping account locks deterministically", "c300003"));

        // Cluster 4: HikariCP connection pool exhaustion
        list.add(new FixtureBug(10L, "CONN_POOL_EXHAUSTED", "SQLTransientConnectionException",
                "SQLTransientConnectionException|ReportExporter.streamRows|ExportController.download",
                "HikariPool timeout waiting for JDBC connection",
                """
                java.sql.SQLTransientConnectionException: HikariPool-1 - Connection is not available, request timed out after 30000ms
                \tat com.acme.reporting.ReportExporter.streamRows(ReportExporter.java:53)
                \tat com.acme.reporting.ExportController.download(ExportController.java:27)
                """,
                "Close ResultSet and Connection via try-with-resources", "c400001"));
        list.add(new FixtureBug(11L, "CONN_POOL_EXHAUSTED", "SQLTransientConnectionException",
                "SQLTransientConnectionException|ReportExporter.streamRows|ExportController.download",
                "Leaked DB socket starves Hikari pool",
                """
                java.sql.SQLTransientConnectionException: HikariPool-1 - Connection is not available under export load
                \tat com.acme.reporting.ReportExporter.streamRows(ReportExporter.java:55)
                \tat com.acme.reporting.ExportController.download(ExportController.java:30)
                """,
                "Release JDBC connection stream in finally block", "c400002"));
        list.add(new FixtureBug(12L, "CONN_POOL_EXHAUSTED", "SQLTransientConnectionException",
                "SQLTransientConnectionException|StatementReader.fetchCursor|ArchiveJob.run",
                "Database connection leak exhausts datasource sockets",
                """
                java.sql.SQLTransientConnectionException: Datasource socket pool starved due to unclosed jdbc cursor handle
                \tat com.acme.reporting.StatementReader.fetchCursor(StatementReader.java:81)
                \tat com.acme.reporting.ArchiveJob.run(ArchiveJob.java:45)
                """,
                "Use AutoCloseable jdbc cursor wrapper", "c400003"));

        // Cluster 5: Jackson Java 8 OffsetDateTime missing JavaTimeModule
        list.add(new FixtureBug(13L, "JACKSON_JSR310", "InvalidDefinitionException",
                "InvalidDefinitionException|WebhookPayloadMapper.serialize|WebhookDispatcher.send",
                "Jackson fails to serialize OffsetDateTime without JavaTimeModule",
                """
                tools.jackson.databind.exc.InvalidDefinitionException: Java 8 date/time type java.time.OffsetDateTime not supported by default: register JavaTimeModule
                \tat com.acme.notify.WebhookPayloadMapper.serialize(WebhookPayloadMapper.java:38)
                \tat com.acme.notify.WebhookDispatcher.send(WebhookDispatcher.java:90)
                """,
                "Register JavaTimeModule on ObjectMapper", "c500001"));
        list.add(new FixtureBug(14L, "JACKSON_JSR310", "InvalidDefinitionException",
                "InvalidDefinitionException|WebhookPayloadMapper.serialize|WebhookDispatcher.send",
                "Instant serialization fails in ObjectMapper",
                """
                tools.jackson.databind.exc.InvalidDefinitionException: Java 8 date/time type java.time.Instant not supported by default
                \tat com.acme.notify.WebhookPayloadMapper.serialize(WebhookPayloadMapper.java:40)
                \tat com.acme.notify.WebhookDispatcher.send(WebhookDispatcher.java:94)
                """,
                "Add jackson-datatype-jsr310 module", "c500002"));
        list.add(new FixtureBug(15L, "JACKSON_JSR310", "InvalidDefinitionException",
                "InvalidDefinitionException|InvoiceJsonWriter.encode|BillingPublisher.publish",
                "LocalDateTime JSON marshaling fails in custom mapper",
                """
                tools.jackson.databind.exc.InvalidDefinitionException: Cannot serialize temporal LocalDateTime timestamp without jsr310 module registered
                \tat com.acme.billing.InvoiceJsonWriter.encode(InvoiceJsonWriter.java:29)
                \tat com.acme.billing.BillingPublisher.publish(BillingPublisher.java:51)
                """,
                "Use injected Spring Boot JsonMapper with jsr310", "c500003"));

        // Cluster 6: JWT clock skew rejection (shares IllegalStateException possibility on 3rd variant)
        list.add(new FixtureBug(16L, "JWT_CLOCK_SKEW", "JwtValidationException",
                "JwtValidationException|TokenVerifier.verify|AuthFilter.authenticate",
                "JWT nbf rejected due to 5s clock skew",
                """
                org.springframework.security.oauth2.jwt.JwtValidationException: Jwt used before nbf claim due to node clock skew
                \tat com.acme.auth.TokenVerifier.verify(TokenVerifier.java:62)
                \tat com.acme.auth.AuthFilter.authenticate(AuthFilter.java:47)
                """,
                "Configure 60s allowed clock skew leeway", "c600001"));
        list.add(new FixtureBug(17L, "JWT_CLOCK_SKEW", "JwtValidationException",
                "JwtValidationException|TokenVerifier.verify|AuthFilter.authenticate",
                "Bearer token iat timestamp fails with NTP drift",
                """
                org.springframework.security.oauth2.jwt.JwtValidationException: Token issued-at iat rejected under NTP drift
                \tat com.acme.auth.TokenVerifier.verify(TokenVerifier.java:64)
                \tat com.acme.auth.AuthFilter.authenticate(AuthFilter.java:50)
                """,
                "Enable JwtTimestampValidator clockSkew Duration.ofSeconds(60)", "c600002"));
        list.add(new FixtureBug(18L, "JWT_CLOCK_SKEW", "IllegalStateException",
                "IllegalStateException|SsoCallbackHandler.exchange|LoginController.callback",
                "OIDC bearer assertion fails from host time drift",
                """
                java.lang.IllegalStateException: OIDC bearer assertion not-before timestamp failed because worker clock drift exceeded zero tolerance
                \tat com.acme.auth.SsoCallbackHandler.exchange(SsoCallbackHandler.java:77)
                \tat com.acme.auth.LoginController.callback(LoginController.java:33)
                """,
                "Allow 60s clock leeway in OIDC JWT validator", "c600003"));

        // Cluster 7: Kafka poison pill deserialization loop (3rd variant also IllegalStateException!)
        list.add(new FixtureBug(19L, "KAFKA_POISON_PILL", "RecordDeserializationException",
                "RecordDeserializationException|OrderEventConsumer.poll|KafkaWorkerLoop.run",
                "Corrupt Avro payload triggers infinite Kafka retry",
                """
                org.apache.kafka.common.errors.RecordDeserializationException: Error deserializing key/value for partition orders-3 at offset 9912
                \tat com.acme.events.OrderEventConsumer.poll(OrderEventConsumer.java:44)
                \tat com.acme.events.KafkaWorkerLoop.run(KafkaWorkerLoop.java:101)
                """,
                "Wrap deserializer with ErrorHandlingDeserializer + DLT", "c700001"));
        list.add(new FixtureBug(20L, "KAFKA_POISON_PILL", "RecordDeserializationException",
                "RecordDeserializationException|OrderEventConsumer.poll|KafkaWorkerLoop.run",
                "Malformed JSON event blocks partition offset",
                """
                org.apache.kafka.common.errors.RecordDeserializationException: Malformed payload poison pill stuck on partition offset
                \tat com.acme.events.OrderEventConsumer.poll(OrderEventConsumer.java:48)
                \tat com.acme.events.KafkaWorkerLoop.run(KafkaWorkerLoop.java:105)
                """,
                "Route poison message to dead-letter topic", "c700002"));
        list.add(new FixtureBug(21L, "KAFKA_POISON_PILL", "IllegalStateException",
                "IllegalStateException|DeadLetterDecoder.decode|StreamProcessor.process",
                "Corrupt broker record stalls consumer offset commit",
                """
                java.lang.IllegalStateException: Corrupt avro message payload blocking partition offset commit until routed to dead-letter
                \tat com.acme.events.DeadLetterDecoder.decode(DeadLetterDecoder.java:57)
                \tat com.acme.events.StreamProcessor.process(StreamProcessor.java:83)
                """,
                "Dead-letter poison event payload via ErrorHandlingDeserializer", "c700003"));

        // Cluster 8: Redis cluster MOVED slot failover (3rd variant IllegalStateException!)
        list.add(new FixtureBug(22L, "REDIS_CLUSTER_MOVED", "RedisCommandExecutionException",
                "RedisCommandExecutionException|SessionCacheClient.get|SessionFilter.doFilter",
                "Redis cluster MOVED slot after primary failover",
                """
                io.lettuce.core.RedisCommandExecutionException: MOVED 7412 10.0.4.18:6379 after Redis shard failover
                \tat com.acme.cache.SessionCacheClient.get(SessionCacheClient.java:36)
                \tat com.acme.cache.SessionFilter.doFilter(SessionFilter.java:54)
                """,
                "Enable adaptive ClusterTopologyRefreshOptions", "c800001"));
        list.add(new FixtureBug(23L, "REDIS_CLUSTER_MOVED", "RedisCommandExecutionException",
                "RedisCommandExecutionException|SessionCacheClient.get|SessionFilter.doFilter",
                "Stale Lettuce topology fails with MOVED error",
                """
                io.lettuce.core.RedisCommandExecutionException: MOVED slot redirection loop when shard topology becomes stale
                \tat com.acme.cache.SessionCacheClient.get(SessionCacheClient.java:39)
                \tat com.acme.cache.SessionFilter.doFilter(SessionFilter.java:58)
                """,
                "Refresh Lettuce cluster slot topology dynamically", "c800002"));
        list.add(new FixtureBug(24L, "REDIS_CLUSTER_MOVED", "IllegalStateException",
                "IllegalStateException|RateCounterStore.increment|RateLimitFilter.apply",
                "Cache hashslot migration causes stale shard topology error",
                """
                java.lang.IllegalStateException: Cache shard hashslot redirection after failover requires periodic topology refresh
                \tat com.acme.cache.RateCounterStore.increment(RateCounterStore.java:49)
                \tat com.acme.cache.RateLimitFilter.apply(RateLimitFilter.java:28)
                """,
                "Turn on periodic cluster topology refresh options", "c800003"));

        return list;
    }

    /**
     * Deterministic 64-d semantic concept embedding simulating dense embeddings without external API keys.
     */
    private static final class SemanticConceptEmbeddingProvider implements EmbeddingProvider {

        private static final List<Set<String>> CONCEPT_BUCKETS = List.of(
                Set.of("discount", "coupon", "promo", "voucher", "rebate", "pricing", "basket", "cart"),
                Set.of("shipping", "freight", "postal", "postalcode", "zip", "postcode", "parcel", "cargo", "carrier", "address"),
                Set.of("deadlock", "lock", "locking", "mutex", "contention", "ledger", "settlement", "bookkeeping", "reconcile"),
                Set.of("hikari", "hikaripool", "pool", "datasource", "socket", "sockets", "leak", "leaked", "unclosed", "cursor", "starved"),
                Set.of("jackson", "jsr310", "javatimemodule", "offsetdatetime", "instant", "localdatetime", "temporal", "date", "serialize", "marshaling"),
                Set.of("jwt", "oidc", "nbf", "iat", "clock", "skew", "drift", "leeway", "bearer", "ntp", "timestamp"),
                Set.of("kafka", "avro", "poison", "deserializing", "partition", "offset", "dead", "letter", "dlt", "malformed", "corrupt", "broker"),
                Set.of("redis", "lettuce", "moved", "slot", "hashslot", "shard", "topology", "failover", "redirection", "cache"),
                Set.of("null", "nullpointerexception", "missing", "absent"),
                Set.of("timeout", "exception", "error", "failed")
        );

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public Optional<float[]> embed(String text) {
            if (text == null || text.isBlank()) {
                return Optional.empty();
            }
            float[] vec = new float[64];
            String[] tokens = text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
            for (String token : tokens) {
                if (token.length() < 2) {
                    continue;
                }
                for (int b = 0; b < CONCEPT_BUCKETS.size(); b++) {
                    if (CONCEPT_BUCKETS.get(b).contains(token)) {
                        vec[b] += 3.0f;
                    }
                }
                int hashSlot = 16 + Math.floorMod(token.hashCode(), 48);
                vec[hashSlot] += 0.35f;
            }
            double norm = 0.0;
            for (float v : vec) {
                norm += v * v;
            }
            if (norm == 0.0) {
                return Optional.empty();
            }
            float inv = (float) (1.0 / Math.sqrt(norm));
            for (int i = 0; i < vec.length; i++) {
                vec[i] *= inv;
            }
            return Optional.of(vec);
        }
    }

    /**
     * In-memory SearchStore implementing exact signature, lexical OR-token TF, and cosine vector queries
     * while enforcing {@code excludeBugRecordId} and {@code excludeCommitSha}.
     */
    private static final class BenchmarkSearchStore implements SearchStore {

        private record IndexedDoc(
                FixtureBug bug,
                String fullTextLower,
                float[] embedding
        ) {
        }

        private final List<IndexedDoc> docs = new ArrayList<>();

        BenchmarkSearchStore(List<FixtureBug> corpus, EmbeddingProvider embeddingProvider) {
            for (FixtureBug bug : corpus) {
                String combined = bug.title() + "\n" + bug.bodyTrace() + "\n" + bug.diffSummary();
                float[] vec = embeddingProvider.embed(combined).orElse(new float[64]);
                docs.add(new IndexedDoc(bug, combined.toLowerCase(Locale.ROOT), vec));
            }
        }

        @Override
        public List<BugCandidateRow> findBySignature(
                TenantPrincipal principal, String repo, String traceSignature, String exceptionType,
                int limit, Long excludeBugRecordId, String excludeCommitSha
        ) {
            List<IndexedDoc> matched = new ArrayList<>();
            Map<Long, Double> scores = new HashMap<>();
            for (IndexedDoc doc : docs) {
                if (isExcluded(doc.bug(), excludeBugRecordId, excludeCommitSha)) {
                    continue;
                }
                double s = 0.0;
                if (traceSignature != null && traceSignature.equals(doc.bug().traceSignature())) {
                    s = 1.0;
                } else if (exceptionType != null && exceptionType.equals(doc.bug().exceptionType())) {
                    s = 0.5;
                }
                if (s > 0.0) {
                    matched.add(doc);
                    scores.put(doc.bug().bugRecordId(), s);
                }
            }
            matched.sort(Comparator.<IndexedDoc>comparingDouble(d -> scores.get(d.bug().bugRecordId())).reversed()
                    .thenComparingLong(d -> d.bug().bugRecordId()));
            return matched.stream().limit(limit)
                    .map(d -> toRow(d, scores.get(d.bug().bugRecordId())))
                    .toList();
        }

        @Override
        public List<BugCandidateRow> findByKeyword(
                TenantPrincipal principal, String repo, String orTsQuery,
                int limit, Long excludeBugRecordId, String excludeCommitSha
        ) {
            if (orTsQuery == null || orTsQuery.isBlank()) {
                return List.of();
            }
            Set<String> terms = new LinkedHashSet<>();
            for (String t : orTsQuery.split("\\|")) {
                String clean = t.trim().toLowerCase(Locale.ROOT);
                if (!clean.isEmpty()) {
                    terms.add(clean);
                }
            }
            List<IndexedDoc> matched = new ArrayList<>();
            Map<Long, Double> scores = new HashMap<>();
            for (IndexedDoc doc : docs) {
                if (isExcluded(doc.bug(), excludeBugRecordId, excludeCommitSha)) {
                    continue;
                }
                long hits = terms.stream().filter(doc.fullTextLower()::contains).count();
                if (hits > 0) {
                    matched.add(doc);
                    scores.put(doc.bug().bugRecordId(), (double) hits / Math.max(1, terms.size()));
                }
            }
            matched.sort(Comparator.<IndexedDoc>comparingDouble(d -> scores.get(d.bug().bugRecordId())).reversed()
                    .thenComparingLong(d -> d.bug().bugRecordId()));
            return matched.stream().limit(limit)
                    .map(d -> toRow(d, scores.get(d.bug().bugRecordId())))
                    .toList();
        }

        @Override
        public List<BugCandidateRow> findByVector(
                TenantPrincipal principal, String repo, float[] queryEmbedding,
                int limit, Long excludeBugRecordId, String excludeCommitSha
        ) {
            List<IndexedDoc> matched = new ArrayList<>();
            Map<Long, Double> scores = new HashMap<>();
            for (IndexedDoc doc : docs) {
                if (isExcluded(doc.bug(), excludeBugRecordId, excludeCommitSha)) {
                    continue;
                }
                double cos = cosine(queryEmbedding, doc.embedding());
                if (cos >= 0.58) {
                    matched.add(doc);
                    scores.put(doc.bug().bugRecordId(), cos);
                }
            }
            matched.sort(Comparator.<IndexedDoc>comparingDouble(d -> scores.get(d.bug().bugRecordId())).reversed()
                    .thenComparingLong(d -> d.bug().bugRecordId()));
            return matched.stream().limit(limit)
                    .map(d -> toRow(d, scores.get(d.bug().bugRecordId())))
                    .toList();
        }

        @Override
        public Map<Long, long[]> findFeedbackCounts(long tenantId, List<Long> bugRecordIds) {
            return Map.of();
        }

        @Override
        public List<RetrievedChunk> findChunksForBugRecord(long tenantId, long bugRecordId) {
            return List.of();
        }

        @Override
        public int countNewerCommitsTouchingFiles(
                long tenantId, long repoId, Instant committedAt, List<String> changedFiles
        ) {
            return 0;
        }

        private static boolean isExcluded(FixtureBug bug, Long excludeId, String excludeSha) {
            if (excludeId != null && bug.bugRecordId() == excludeId) {
                return true;
            }
            return excludeSha != null && excludeSha.equals(bug.commitSha());
        }

        private static double cosine(float[] a, float[] b) {
            double dot = 0.0;
            for (int i = 0; i < Math.min(a.length, b.length); i++) {
                dot += a[i] * b[i];
            }
            return dot;
        }

        private static BugCandidateRow toRow(IndexedDoc d, double score) {
            FixtureBug b = d.bug();
            return new BugCandidateRow(
                    b.bugRecordId(), 1L, "acme/platform", (int) (100 + b.bugRecordId()),
                    b.title(), b.bodyTrace(), b.exceptionType(), b.traceSignature(),
                    1000L + b.bugRecordId(), b.commitSha(),
                    "https://github.com/acme/platform/commit/" + b.commitSha(),
                    b.diffSummary(), List.of("src/main/java/Service.java"),
                    b.diffSummary(), new BigDecimal("0.95"), Instant.parse("2026-01-01T00:00:00Z"),
                    2000L + b.bugRecordId(), "FIX_DIFF", b.diffSummary(), score
            );
        }
    }
}
