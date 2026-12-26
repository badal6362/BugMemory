package com.bugmemory.web;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.eval.EvaluationModels.EvaluationReport;
import com.bugmemory.eval.RetrievalEvaluationService;
import com.bugmemory.observability.BugMemoryMetricsService;
import com.bugmemory.observability.BugMemoryMetricsService.ObservabilitySnapshot;
import com.bugmemory.parse.ParsedStackTrace;
import com.bugmemory.parse.ParsedStackTrace.StackFrame;
import com.bugmemory.parse.StackTraceParser;
import com.bugmemory.search.SearchModels.BugCandidateRow;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.StaleFixInfo;
import com.bugmemory.search.SearchStore;
import com.bugmemory.search.StaleFixDetector;
import com.bugmemory.security.AppUserDetails;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import com.bugmemory.security.UserRegistrationService;
import com.bugmemory.web.RepoCatalogRepository.AuditLogView;
import com.bugmemory.web.RepoCatalogRepository.BugDetailRecord;
import com.bugmemory.web.RepoCatalogRepository.BugSummary;
import com.bugmemory.web.RepoCatalogRepository.IngestionJobView;
import com.bugmemory.web.RepoCatalogRepository.LinkConfidenceStatView;
import com.bugmemory.web.RepoCatalogRepository.RepoCatalogItem;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class SpaApiController {

    private static final Pattern SAFE_GITHUB_COMMIT_URL = Pattern.compile(
            "^https://github\\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/commit/[0-9a-fA-F]{6,40}$"
    );

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {
    }

    public record RegisterRequest(@NotBlank String username, @NotBlank String password) {
    }

    public record AuthUserDto(
            String username,
            long tenantId,
            String role,
            int sessionExpiresInSeconds
    ) {
    }

    public record BugDetailResponse(
            long bugRecordId,
            long repoId,
            String repositoryFullName,
            int githubNumber,
            String titleRedacted,
            String bodyRedacted,
            String exceptionType,
            String traceSignature,
            List<StackFrame> historicalFrames,
            Instant fixedAt,
            String commitSha,
            String commitUrl,
            boolean commitUrlVerified,
            String commitMessageRedacted,
            BigDecimal linkConfidence,
            String linkSource,
            List<String> changedFiles,
            String diffRedacted,
            StaleFixInfo staleFixInfo,
            List<RetrievedChunk> retrievedChunks
    ) {
    }

    public record RateLimitTelemetryDto(
            int requestsRemaining,
            int requestsLimit,
            int llmTokensUsedToday,
            int llmDailyTokenQuota
    ) {
    }

    public record AdminOverviewResponse(
            List<IngestionJobView> jobs,
            RateLimitTelemetryDto rateLimit,
            List<LinkConfidenceStatView> linkConfidenceStats,
            List<AuditLogView> auditLogs,
            EvaluationReport latestEvaluation,
            ObservabilitySnapshot observability
    ) {
    }

    private final AuthenticationManager authenticationManager;
    private final RepoCatalogRepository repoCatalogRepository;
    private final SearchStore searchStore;
    private final StaleFixDetector staleFixDetector;
    private final StackTraceParser stackTraceParser;
    private final RetrievalEvaluationService evaluationService;
    private final AuditLogService auditLogService;
    private final BugMemoryProperties properties;
    private final Optional<BugMemoryMetricsService> metricsService;
    private final Optional<UserRegistrationService> userRegistrationService;
    private final SecurityContextRepository securityContextRepository =
            new HttpSessionSecurityContextRepository();

    public SpaApiController(
            AuthenticationManager authenticationManager,
            RepoCatalogRepository repoCatalogRepository,
            SearchStore searchStore,
            StaleFixDetector staleFixDetector,
            StackTraceParser stackTraceParser,
            RetrievalEvaluationService evaluationService,
            AuditLogService auditLogService,
            BugMemoryProperties properties,
            ObjectProvider<BugMemoryMetricsService> metricsServiceProvider,
            ObjectProvider<UserRegistrationService> registrationServiceProvider
    ) {
        this.authenticationManager = authenticationManager;
        this.repoCatalogRepository = repoCatalogRepository;
        this.searchStore = searchStore;
        this.staleFixDetector = staleFixDetector;
        this.stackTraceParser = stackTraceParser;
        this.evaluationService = evaluationService;
        this.auditLogService = auditLogService;
        this.properties = properties;
        this.metricsService = Optional.ofNullable(metricsServiceProvider.getIfAvailable());
        this.userRegistrationService = Optional.ofNullable(registrationServiceProvider.getIfAvailable());
    }

    @GetMapping("/auth/me")
    public ResponseEntity<AuthUserDto> me(HttpServletRequest request) {
        TenantPrincipal principal = TenantContext.current().orElse(null);
        if (principal == null || "anonymous".equals(principal.username())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        HttpSession session = request.getSession(false);
        int timeout = session != null && session.getMaxInactiveInterval() > 0
                ? session.getMaxInactiveInterval()
                : 1800;
        String normalizedRole = isAdmin(principal) ? "ADMIN" : "USER";
        return ResponseEntity.ok(new AuthUserDto(
                principal.username(), principal.tenantId(), normalizedRole, timeout));
    }

    @PostMapping("/auth/login")
    public ResponseEntity<AuthUserDto> login(
            @Valid @RequestBody LoginRequest body,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        try {
            Authentication auth = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(body.username().trim(), body.password())
            );
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(auth);
            SecurityContextHolder.setContext(context);
            securityContextRepository.saveContext(context, request, response);

            long tenantId = 1L;
            String role = auth.getAuthorities().stream()
                    .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()))
                    ? "ADMIN" : "USER";
            if (auth.getPrincipal() instanceof AppUserDetails details) {
                tenantId = details.getTenantId();
            }
            auditLogService.record(tenantId, auth.getName(), "AUTH_LOGIN", "SESSION", auth.getName(), "OK", "");
            HttpSession session = request.getSession(false);
            int timeout = session != null && session.getMaxInactiveInterval() > 0
                    ? session.getMaxInactiveInterval() : 1800;
            return ResponseEntity.ok(new AuthUserDto(auth.getName(), tenantId, role, timeout));
        } catch (AuthenticationException ex) {
            auditLogService.record(1L, body.username().trim(), "AUTH_LOGIN", "SESSION", "WEB", "REJECTED", "Bad credentials");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
    }

    @PostMapping("/auth/register")
    public ResponseEntity<?> register(
            @Valid @RequestBody RegisterRequest body,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        if (userRegistrationService.isEmpty()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Registration service unavailable"));
        }
        var result = userRegistrationService.get()
                .registerUser(body.username(), body.password(), request, response);
        if (!result.success()) {
            return ResponseEntity.status(result.status())
                    .body(Map.of("error", result.errorMessage()));
        }
        HttpSession session = request.getSession(false);
        int timeout = session != null && session.getMaxInactiveInterval() > 0
                ? session.getMaxInactiveInterval() : 1800;
        var user = result.user();
        return ResponseEntity.status(HttpStatus.CREATED).body(
                new AuthUserDto(user.username(), user.tenantId(), user.role(), timeout));
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/repos")
    public List<RepoCatalogItem> listRepos() {
        TenantPrincipal principal = requirePrincipal();
        return repoCatalogRepository.findAccessibleRepoCatalog(principal);
    }

    @GetMapping("/bugs")
    public List<BugSummary> listBugs() {
        TenantPrincipal principal = requirePrincipal();
        return repoCatalogRepository.findAccessibleBugSummaries(principal, 100);
    }

    @GetMapping("/bugs/{id}")
    public ResponseEntity<BugDetailResponse> getBugDetail(@PathVariable("id") long bugRecordId) {
        TenantPrincipal principal = requirePrincipal();
        BugDetailRecord rec = repoCatalogRepository.findAccessibleBugDetail(principal, bugRecordId)
                .orElse(null);
        if (rec == null) {
            return ResponseEntity.notFound().build();
        }

        ParsedStackTrace parsed = stackTraceParser.parse(rec.bodyRedacted());
        List<RetrievedChunk> chunks = searchStore.findChunksForBugRecord(principal.tenantId(), rec.bugRecordId());
        BugCandidateRow rowForStale = new BugCandidateRow(
                rec.bugRecordId(), rec.repoId(), rec.repositoryFullName(), rec.githubNumber(),
                rec.titleRedacted(), rec.bodyRedacted(), rec.exceptionType(), rec.traceSignature(),
                0L, rec.commitSha(), rec.commitUrl(), rec.commitMessageRedacted(),
                rec.changedFiles(), rec.diffRedacted(), rec.linkConfidence(), rec.fixedAt(),
                0L, "FIX_DIFF", "", 0.0
        );
        StaleFixInfo stale = staleFixDetector.detect(principal.tenantId(), rowForStale);
        boolean commitUrlVerified = rec.commitUrl() != null
                && SAFE_GITHUB_COMMIT_URL.matcher(rec.commitUrl()).matches();

        return ResponseEntity.ok(new BugDetailResponse(
                rec.bugRecordId(),
                rec.repoId(),
                rec.repositoryFullName(),
                rec.githubNumber(),
                rec.titleRedacted(),
                rec.bodyRedacted(),
                rec.exceptionType() == null ? "UnknownException" : rec.exceptionType(),
                rec.traceSignature() == null ? "" : rec.traceSignature(),
                parsed.frames(),
                rec.fixedAt(),
                rec.commitSha(),
                rec.commitUrl(),
                commitUrlVerified,
                rec.commitMessageRedacted(),
                rec.linkConfidence(),
                rec.linkSource(),
                rec.changedFiles(),
                rec.diffRedacted(),
                stale,
                chunks
        ));
    }

    @GetMapping("/ingest/jobs/{jobId}")
    public ResponseEntity<IngestionJobView> getIngestionJob(@PathVariable("jobId") long jobId) {
        TenantPrincipal principal = requirePrincipal();
        return repoCatalogRepository.findJobById(principal.tenantId(), jobId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/admin/overview")
    public AdminOverviewResponse adminOverview() {
        TenantPrincipal principal = requirePrincipal();
        List<IngestionJobView> jobs = repoCatalogRepository.findRecentJobs(principal.tenantId(), 20);
        List<LinkConfidenceStatView> linkStats = repoCatalogRepository.findLinkConfidenceStats(principal.tenantId());
        List<AuditLogView> auditLogs = repoCatalogRepository.findRecentAuditLogs(principal.tenantId(), 30);
        EvaluationReport eval = evaluationService.evaluateDatabaseFixedBugs(null);

        ObservabilitySnapshot snapshot = metricsService
                .map(BugMemoryMetricsService::snapshot)
                .orElse(new ObservabilitySnapshot(0L, 0L, 0.0, 0L, 0L, 0L, 0.0, 0L, 0L, 1.0));

        int rpmLimit = properties.security().rateLimitPerMinute();
        int dailyQuota = properties.ai().dailyTokenQuota();
        int tokensToday = (int) Math.min(Integer.MAX_VALUE, snapshot.promptTokens() + snapshot.completionTokens());
        RateLimitTelemetryDto rateLimit = new RateLimitTelemetryDto(rpmLimit, rpmLimit, tokensToday, dailyQuota);

        return new AdminOverviewResponse(jobs, rateLimit, linkStats, auditLogs, eval, snapshot);
    }

    private static TenantPrincipal requirePrincipal() {
        return TenantContext.current()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context required"));
    }

    private static boolean isAdmin(TenantPrincipal principal) {
        return "ADMIN".equalsIgnoreCase(principal.role()) || "ROLE_ADMIN".equalsIgnoreCase(principal.role());
    }
}
