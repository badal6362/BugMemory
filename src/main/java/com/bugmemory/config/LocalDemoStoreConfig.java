package com.bugmemory.config;

import com.bugmemory.eval.EvaluationModels.IndexedFixedBug;
import com.bugmemory.eval.EvaluationRepository;
import com.bugmemory.feedback.FeedbackRepository;
import com.bugmemory.ingest.GitHubModels.FixLinkCandidate;
import com.bugmemory.ingest.GitHubModels.GitHubCommitDto;
import com.bugmemory.ingest.GitHubModels.GitHubIssueDto;
import com.bugmemory.ingest.GitHubModels.LinkSource;
import com.bugmemory.ingest.IngestionRepository;
import com.bugmemory.parse.NoiseStripper;
import com.bugmemory.parse.ParsedStackTrace;
import com.bugmemory.parse.StackTraceParser;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.SearchModels.BugCandidateRow;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchStore;
import com.bugmemory.security.AppUserRepository;
import com.bugmemory.security.AuditLogRepository;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import com.bugmemory.verify.VerificationCommitLookup;
import com.bugmemory.web.RepoCatalogRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Self-contained zero-Docker local demo store implementing all BugMemory
 * persistence interfaces in memory when {@code --spring.profiles.active=local} is active.
 */
@Configuration
@Profile("local")
public class LocalDemoStoreConfig {

    private record DemoBug(
            long bugRecordId,
            long tenantId,
            long repoId,
            String repoFullName,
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
            LinkSource linkSource,
            Instant committedAt,
            List<RetrievedChunk> chunks
    ) {
    }

    private static final class DemoData {
        final Map<String, AppUserRepository.AppUserRecord> users = new ConcurrentHashMap<>();
        final Map<Long, Set<Long>> userRepoGrants = new ConcurrentHashMap<>();
        final List<DemoBug> bugs = new CopyOnWriteArrayList<>();
        final List<RepoCatalogRepository.IngestionJobView> jobs = new CopyOnWriteArrayList<>();
        final List<RepoCatalogRepository.AuditLogView> auditLogs = new CopyOnWriteArrayList<>();
        final Map<Long, long[]> feedbackCounts = new ConcurrentHashMap<>();
        final AtomicLong idSeq = new AtomicLong(1000L);

        DemoData(PasswordEncoder encoder, BugMemoryProperties props) {
            String adminPass = (props.security().adminPassword() == null || props.security().adminPassword().isBlank())
                    ? "demo-admin-pass" : props.security().adminPassword();
            String adminUser = (props.security().adminUsername() == null || props.security().adminUsername().isBlank())
                    ? "admin" : props.security().adminUsername();

            users.put(adminUser, new AppUserRepository.AppUserRecord(
                    1L, 1L, adminUser, encoder.encode(adminPass), "ADMIN", 50000, 0, LocalDate.now(), true));
            users.put("alice", new AppUserRepository.AppUserRecord(
                    2L, 1L, "alice", encoder.encode("demo-user-pass"), "USER", 20000, 0, LocalDate.now(), true));
            userRepoGrants.put(2L, Set.of(1L));

            bugs.add(new DemoBug(
                    42L, 1L, 1L, "acme/payments", 42,
                    "NullPointerException when discount rule missing on guest checkout",
                    """
                    java.lang.NullPointerException: Cannot invoke "com.acme.checkout.DiscountRule.percent()" because "activeDiscount" is null
                    \tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:84)
                    \tat com.acme.checkout.CartController.checkout(CartController.java:51)
                    """,
                    "NullPointerException",
                    "NullPointerException|PricingService.applyDiscount|CartController.checkout",
                    4201L, "a94f3c1e8b20",
                    "https://github.com/acme/payments/commit/a94f3c1e8b20",
                    "Guard null activeDiscount for guest tiers (Fixes #42)",
                    List.of("src/main/java/com/acme/checkout/DiscountService.java"),
                    "@@ -81,4 +81,8 @@ public Money applyDiscount(Cart cart, DiscountRule activeDiscount) {\n+  if (activeDiscount == null) {\n+    return cart.subtotal();\n+  }\n   return cart.subtotal().applyPercent(activeDiscount.percent());\n }",
                    LinkSource.ISSUE_TIMELINE_PR_CROSS_REF,
                    Instant.parse("2026-11-18T14:22:00Z"),
                    List.of(
                            new RetrievedChunk(501L, "FIX_DIFF", "+if (activeDiscount == null) return cart.subtotal();"),
                            new RetrievedChunk(498L, "BUG_REPORT", "Guest checkout passes null activeDiscount into PricingService.applyDiscount.")
                    )
            ));

            bugs.add(new DemoBug(
                    88L, 1L, 1L, "acme/payments", 88,
                    "CartController passes null promo coupon rule after currency switch",
                    """
                    java.lang.NullPointerException: Cannot evaluate promo coupon rule after currency change
                    \tat com.acme.checkout.CartController.checkout(CartController.java:58)
                    \tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:91)
                    """,
                    "NullPointerException",
                    "NullPointerException|CartController.checkout|PricingService.applyDiscount",
                    8801L, "b12e88d40f11",
                    "https://github.com/acme/payments/commit/b12e88d40f11",
                    "Rehydrate promo rule on currency change (Fixes #88)",
                    List.of("src/main/java/com/acme/checkout/PricingService.java",
                            "src/main/java/com/acme/checkout/CartController.java"),
                    "@@ -48,3 +48,6 @@ public CheckoutResult checkout(CartRequest req) {\n+  pricingService.refreshDiscountContext(req.currency());\n   return pricingService.applyDiscount(cart, rule);\n }",
                    LinkSource.PR_CLOSING_KEYWORD,
                    Instant.parse("2026-07-04T09:10:00Z"),
                    List.of(new RetrievedChunk(881L, "FIX_DIFF", "+pricingService.refreshDiscountContext(req.currency());"))
            ));

            // Newer commit touching PricingService.java so bug #88 triggers real StaleFixDetector!
            bugs.add(new DemoBug(
                    95L, 1L, 1L, "acme/payments", 95,
                    "Refactor PricingService rounding mode for multi-currency tiers",
                    """
                    java.lang.ArithmeticException: Rounding necessary on sub-cent currency adjustment
                    \tat com.acme.checkout.PricingService.roundSubtotal(PricingService.java:108)
                    """,
                    "ArithmeticException",
                    "ArithmeticException|PricingService.roundSubtotal",
                    9501L, "d4409981abcd",
                    "https://github.com/acme/payments/commit/d4409981abcd",
                    "Use HALF_EVEN rounding in PricingService (Fixes #95)",
                    List.of("src/main/java/com/acme/checkout/PricingService.java"),
                    "@@ -106,2 +106,3 @@ return total.setScale(2, RoundingMode.HALF_EVEN);",
                    LinkSource.ISSUE_TIMELINE_CLOSED,
                    Instant.parse("2026-12-01T11:00:00Z"),
                    List.of(new RetrievedChunk(951L, "FIX_DIFF", "+return total.setScale(2, RoundingMode.HALF_EVEN);"))
            ));

            bugs.add(new DemoBug(
                    91L, 1L, 2L, "acme/ledger", 91,
                    "Jackson fails to serialize OffsetDateTime without JavaTimeModule",
                    """
                    tools.jackson.databind.exc.InvalidDefinitionException: Java 8 date/time type OffsetDateTime not supported
                    \tat com.acme.notify.WebhookPayloadMapper.serialize(WebhookPayloadMapper.java:38)
                    """,
                    "InvalidDefinitionException",
                    "InvalidDefinitionException|WebhookPayloadMapper.serialize",
                    9101L, "c77a219f0043",
                    "https://github.com/acme/ledger/commit/c77a219f0043",
                    "Register JavaTimeModule on mapper (Fixes #91)",
                    List.of("src/main/java/com/acme/notify/WebhookPayloadMapper.java"),
                    "@@ -18,1 +18,2 @@ builder.addModule(new JavaTimeModule());",
                    LinkSource.COMMIT_CLOSING_KEYWORD,
                    Instant.parse("2026-09-12T16:40:00Z"),
                    List.of(new RetrievedChunk(912L, "FIX_DIFF", "+builder.addModule(new JavaTimeModule());"))
            ));

            // Tenant 2 bug proving isolation
            bugs.add(new DemoBug(
                    999L, 2L, 3L, "globex/secret", 999,
                    "Tenant 2 confidential failure",
                    "java.lang.NullPointerException\n\tat com.globex.Secret.run(Secret.java:10)",
                    "NullPointerException",
                    "NullPointerException|Secret.run",
                    99901L, "eeee9999aaaa",
                    "https://github.com/globex/secret/commit/eeee9999aaaa",
                    "Secret commit",
                    List.of("Secret.java"),
                    "+secret",
                    LinkSource.ISSUE_TIMELINE_CLOSED,
                    Instant.parse("2026-11-01T00:00:00Z"),
                    List.of(new RetrievedChunk(9991L, "FIX_DIFF", "+secret"))
            ));

            jobs.add(new RepoCatalogRepository.IngestionJobView(
                    104L, "acme/payments", "COMPLETED", 3, Instant.parse("2026-12-06T12:00:00Z"), null));
            jobs.add(new RepoCatalogRepository.IngestionJobView(
                    103L, "acme/ledger", "COMPLETED", 1, Instant.parse("2026-12-06T10:15:00Z"), null));
        }
    }

    @Bean
    DemoData demoData(PasswordEncoder encoder, BugMemoryProperties props) {
        return new DemoData(encoder, props);
    }

    @Bean
    AppUserRepository localAppUserRepository(DemoData data) {
        return new AppUserRepository() {
            @Override
            public Optional<AppUserRecord> findByUsername(String username) {
                return Optional.ofNullable(data.users.get(username));
            }

            @Override
            public Optional<AppUserRecord> createUser(long tenantId, String username, String passwordHash, String role) {
                boolean conflict = data.users.keySet().stream()
                        .anyMatch(existing -> existing.equalsIgnoreCase(username));
                if (conflict) {
                    return Optional.empty();
                }
                long newId = data.idSeq.incrementAndGet();
                AppUserRecord created = new AppUserRecord(
                        newId, tenantId, username, passwordHash, role, 20000, 0, LocalDate.now(), true);
                AppUserRecord existing = data.users.putIfAbsent(username, created);
                if (existing != null) {
                    return Optional.empty();
                }
                data.userRepoGrants.put(newId, Set.of(1L, 2L));
                return Optional.of(created);
            }

            @Override
            public boolean hasRepoAccess(long userId, long tenantId, long repoId) {
                return data.userRepoGrants.getOrDefault(userId, Set.of()).contains(repoId);
            }

            @Override
            public boolean tryConsumeTokens(long userId, int estimatedTokens) {
                return true;
            }
        };
    }

    @Bean
    AuditLogRepository localAuditLogRepository(DemoData data) {
        return (tenantId, actor, action, targetType, targetId, outcome, detailsRedacted) -> {
            if (tenantId == 1L) {
                data.auditLogs.add(0, new RepoCatalogRepository.AuditLogView(
                        data.idSeq.incrementAndGet(), Instant.now(), actor, action, targetType, targetId, outcome));
            }
        };
    }

    @Bean
    RepoCatalogRepository localRepoCatalogRepository(DemoData data) {
        return new RepoCatalogRepository() {
            @Override
            public List<RepoSummary> findAccessibleRepos(TenantPrincipal principal) {
                return findAccessibleRepoCatalog(principal).stream()
                        .map(r -> new RepoSummary(r.id(), r.fullName(), r.lastSyncedAt()))
                        .toList();
            }

            @Override
            public List<RepoCatalogItem> findAccessibleRepoCatalog(TenantPrincipal principal) {
                boolean admin = isAdmin(principal);
                Map<Long, RepoCatalogItem> repos = new LinkedHashMap<>();
                for (DemoBug bug : data.bugs) {
                    if (bug.tenantId() != principal.tenantId()) continue;
                    if (!admin && !data.userRepoGrants.getOrDefault(principal.userId(), Set.of()).contains(bug.repoId())) {
                        continue;
                    }
                    repos.compute(bug.repoId(), (k, existing) -> new RepoCatalogItem(
                            bug.repoId(),
                            bug.repoFullName(),
                            Instant.parse("2026-12-06T12:00:00Z"),
                            existing == null ? 1 : existing.bugCount() + 1
                    ));
                }
                return new ArrayList<>(repos.values());
            }

            @Override
            public Optional<Long> findRepoIdByFullName(long tenantId, String fullName) {
                return data.bugs.stream()
                        .filter(b -> b.tenantId() == tenantId && b.repoFullName().equals(fullName))
                        .map(DemoBug::repoId)
                        .findFirst();
            }

            @Override
            public List<BugSummary> findAccessibleBugSummaries(TenantPrincipal principal, int limit) {
                boolean admin = isAdmin(principal);
                return data.bugs.stream()
                        .filter(b -> b.tenantId() == principal.tenantId())
                        .filter(b -> admin || data.userRepoGrants.getOrDefault(principal.userId(), Set.of()).contains(b.repoId()))
                        .limit(Math.max(1, limit))
                        .map(b -> new BugSummary(b.bugRecordId(), b.repoFullName(), b.githubNumber(),
                                b.titleRedacted(), b.exceptionType(), b.traceSignature(), b.commitSha()))
                        .toList();
            }

            @Override
            public Optional<BugDetailRecord> findAccessibleBugDetail(TenantPrincipal principal, long bugRecordId) {
                boolean admin = isAdmin(principal);
                return data.bugs.stream()
                        .filter(b -> b.tenantId() == principal.tenantId() && b.bugRecordId() == bugRecordId)
                        .filter(b -> admin || data.userRepoGrants.getOrDefault(principal.userId(), Set.of()).contains(b.repoId()))
                        .findFirst()
                        .map(b -> new BugDetailRecord(
                                b.bugRecordId(), b.repoId(), b.repoFullName(), b.githubNumber(),
                                b.titleRedacted(), b.bodyRedacted(), b.exceptionType(), b.traceSignature(),
                                b.committedAt(), b.commitSha(), b.commitUrl(), b.commitMessageRedacted(),
                                b.linkSource().confidence(), b.linkSource().name(), b.changedFiles(), b.diffRedacted()
                        ));
            }

            @Override
            public List<IngestionJobView> findRecentJobs(long tenantId, int limit) {
                return data.jobs.stream().limit(Math.max(1, limit)).toList();
            }

            @Override
            public Optional<IngestionJobView> findJobById(long tenantId, long jobId) {
                return data.jobs.stream().filter(j -> j.jobId() == jobId).findFirst();
            }

            @Override
            public List<LinkConfidenceStatView> findLinkConfidenceStats(long tenantId) {
                return List.of(
                        new LinkConfidenceStatView("ISSUE_TIMELINE_CLOSED", 1, 1.00),
                        new LinkConfidenceStatView("ISSUE_TIMELINE_PR_CROSS_REF", 1, 0.95),
                        new LinkConfidenceStatView("PR_CLOSING_KEYWORD", 1, 0.90),
                        new LinkConfidenceStatView("COMMIT_CLOSING_KEYWORD", 1, 0.90)
                );
            }

            @Override
            public List<AuditLogView> findRecentAuditLogs(long tenantId, int limit) {
                return data.auditLogs.stream().limit(Math.max(1, limit)).toList();
            }
        };
    }

    @Bean
    SearchStore localSearchStore(DemoData data) {
        return new SearchStore() {
            @Override
            public List<BugCandidateRow> findBySignature(
                    TenantPrincipal principal, String repo, String sig, String ex,
                    int limit, Long exclId, String exclSha
            ) {
                return accessibleBugs(data, principal, repo, exclId, exclSha).stream()
                        .map(b -> {
                            double s = (sig != null && sig.equals(b.traceSignature())) ? 1.0
                                    : (ex != null && ex.equals(b.exceptionType())) ? 0.5 : 0.0;
                            return Map.entry(b, s);
                        })
                        .filter(e -> e.getValue() > 0.0)
                        .sorted(Comparator.<Map.Entry<DemoBug, Double>>comparingDouble(Map.Entry::getValue).reversed())
                        .limit(limit)
                        .map(e -> toRow(e.getKey(), e.getValue()))
                        .toList();
            }

            @Override
            public List<BugCandidateRow> findByKeyword(
                    TenantPrincipal principal, String repo, String orTsQuery,
                    int limit, Long exclId, String exclSha
            ) {
                if (orTsQuery == null || orTsQuery.isBlank()) {
                    return List.of();
                }
                List<String> terms = List.of(orTsQuery.toLowerCase(Locale.ROOT).split("\\|"))
                        .stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
                return accessibleBugs(data, principal, repo, exclId, exclSha).stream()
                        .map(b -> {
                            String corpus = (b.titleRedacted() + " " + b.bodyRedacted() + " " + b.diffRedacted())
                                    .toLowerCase(Locale.ROOT);
                            long hits = terms.stream().filter(corpus::contains).count();
                            return Map.entry(b, terms.isEmpty() ? 0.0 : (double) hits / terms.size());
                        })
                        .filter(e -> e.getValue() > 0.0)
                        .sorted(Comparator.<Map.Entry<DemoBug, Double>>comparingDouble(Map.Entry::getValue).reversed())
                        .limit(limit)
                        .map(e -> toRow(e.getKey(), e.getValue()))
                        .toList();
            }

            @Override
            public List<BugCandidateRow> findByVector(
                    TenantPrincipal principal, String repo, float[] queryEmbedding,
                    int limit, Long exclId, String exclSha
            ) {
                return List.of();
            }

            @Override
            public List<RetrievedChunk> findChunksForBugRecord(long tenantId, long bugRecordId) {
                return data.bugs.stream()
                        .filter(b -> b.tenantId() == tenantId && b.bugRecordId() == bugRecordId)
                        .findFirst()
                        .map(DemoBug::chunks)
                        .orElse(List.of());
            }

            @Override
            public Map<Long, long[]> findFeedbackCounts(long tenantId, List<Long> bugRecordIds) {
                Map<Long, long[]> result = new LinkedHashMap<>();
                for (Long id : bugRecordIds) {
                    long[] fb = data.feedbackCounts.get(id);
                    if (fb != null) {
                        result.put(id, fb);
                    }
                }
                return result;
            }

            @Override
            public int countNewerCommitsTouchingFiles(long tenantId, long repoId, Instant committedAt, List<String> changedFiles) {
                if (committedAt == null || changedFiles == null || changedFiles.isEmpty()) {
                    return 0;
                }
                return (int) data.bugs.stream()
                        .filter(b -> b.tenantId() == tenantId && b.repoId() == repoId)
                        .filter(b -> b.committedAt() != null && b.committedAt().isAfter(committedAt))
                        .filter(b -> b.changedFiles().stream().anyMatch(changedFiles::contains))
                        .count();
            }
        };
    }

    @Bean
    FeedbackRepository localFeedbackRepository(DemoData data) {
        return new FeedbackRepository() {
            @Override
            public Optional<Long> findRepoIdForBugRecord(long tenantId, long bugRecordId) {
                return data.bugs.stream()
                        .filter(b -> b.tenantId() == tenantId && b.bugRecordId() == bugRecordId)
                        .map(DemoBug::repoId)
                        .findFirst();
            }

            @Override
            public void insertFeedback(long tenantId, long repoId, Long userId, long bugRecordId,
                    String queryFingerprint, boolean helpful) {
                data.feedbackCounts.compute(bugRecordId, (id, curr) -> {
                    long[] next = curr == null ? new long[]{0L, 0L} : new long[]{curr[0], curr[1]};
                    if (helpful) next[0]++; else next[1]++;
                    return next;
                });
            }
        };
    }

    @Bean
    EvaluationRepository localEvaluationRepository(DemoData data) {
        return (principal, repo) -> data.bugs.stream()
                .filter(b -> b.tenantId() == principal.tenantId())
                .filter(b -> repo == null || repo.isBlank() || b.repoFullName().equals(repo))
                .map(b -> new IndexedFixedBug(b.bugRecordId(), b.repoId(), b.repoFullName(),
                        b.traceSignature(), b.exceptionType(), b.titleRedacted(), b.bodyRedacted(), b.commitSha()))
                .toList();
    }

    @Bean
    VerificationCommitLookup localVerificationCommitLookup(DemoData data) {
        return (tenantId, repoId, commitUrl, commitSha) -> data.bugs.stream()
                .anyMatch(b -> b.tenantId() == tenantId && b.repoId() == repoId
                        && b.commitUrl().equals(commitUrl) && b.commitSha().equals(commitSha));
    }

    @Bean
    IngestionRepository localIngestionRepository(DemoData data, RedactionService redaction, StackTraceParser parser) {
        return new IngestionRepository() {
            @Override
            public RepoState upsertRepo(long tenantId, String owner, String name, String encToken, String keyVersion) {
                return new RepoState(99L, tenantId, owner + "/" + name, encToken, null, Instant.now());
            }

            @Override
            public long createJob(long tenantId, long repoId, String status) {
                long jobId = data.idSeq.incrementAndGet();
                data.jobs.add(0, new RepoCatalogRepository.IngestionJobView(
                        jobId, "repo#" + repoId, status, 0, Instant.now(), null));
                return jobId;
            }

            @Override
            public void markJobRunning(long tenantId, long jobId) {
            }

            @Override
            public void completeJob(long tenantId, long jobId, long repoId, String etag, Instant syncedAt, int recordsProcessed) {
            }

            @Override
            public void failJob(long tenantId, long jobId, String errorRedacted) {
            }

            @Override
            public long upsertBugRecord(long tenantId, long repoId, String sourceType, GitHubIssueDto issue,
                    String exceptionType, String traceSignature) {
                return data.idSeq.incrementAndGet();
            }

            @Override
            public Set<Integer> findKnownIssueNumbers(long tenantId, long repoId) {
                return Set.of();
            }

            @Override
            public Optional<Long> findBugRecordId(long tenantId, long repoId, String sourceType, int githubNumber) {
                return Optional.empty();
            }

            @Override
            public Optional<Long> upsertFix(long tenantId, long repoId, long bugRecordId, FixLinkCandidate link,
                    GitHubCommitDto redactedCommit) {
                return Optional.empty();
            }

            @Override
            public void upsertChunk(long tenantId, long repoId, long bugRecordId, long fixId, int chunkIndex,
                    String chunkType, String contentRedacted, float[] embedding) {
            }

            @Override
            public List<BugChunkTarget> findFixTargetsForChunking(long tenantId, long repoId) {
                return List.of();
            }

            @Override
            public Optional<RepoState> findRepoByFullName(long tenantId, String fullName) {
                return Optional.empty();
            }
        };
    }

    private static List<DemoBug> accessibleBugs(
            DemoData data, TenantPrincipal principal, String repo, Long exclId, String exclSha
    ) {
        boolean admin = isAdmin(principal);
        return data.bugs.stream()
                .filter(b -> b.tenantId() == principal.tenantId())
                .filter(b -> admin || data.userRepoGrants.getOrDefault(principal.userId(), Set.of()).contains(b.repoId()))
                .filter(b -> repo == null || repo.isBlank() || b.repoFullName().equals(repo))
                .filter(b -> exclId == null || b.bugRecordId() != exclId)
                .filter(b -> exclSha == null || !exclSha.equals(b.commitSha()))
                .toList();
    }

    private static BugCandidateRow toRow(DemoBug b, double signalScore) {
        RetrievedChunk firstChunk = b.chunks().isEmpty()
                ? new RetrievedChunk(0L, "BUG_REPORT", "") : b.chunks().getFirst();
        return new BugCandidateRow(
                b.bugRecordId(), b.repoId(), b.repoFullName(), b.githubNumber(),
                b.titleRedacted(), b.bodyRedacted(), b.exceptionType(), b.traceSignature(),
                b.fixId(), b.commitSha(), b.commitUrl(), b.commitMessageRedacted(),
                b.changedFiles(), b.diffRedacted(), b.linkSource().confidence(), b.committedAt(),
                firstChunk.chunkId(), firstChunk.chunkType(), firstChunk.contentRedacted(), signalScore
        );
    }

    private static boolean isAdmin(TenantPrincipal principal) {
        return "ADMIN".equalsIgnoreCase(principal.role()) || "ROLE_ADMIN".equalsIgnoreCase(principal.role());
    }
}
