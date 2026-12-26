package com.bugmemory.web;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bugmemory.eval.EvaluationModels.EvaluationReport;
import com.bugmemory.eval.RetrievalEvaluationService;
import com.bugmemory.parse.NoiseStripper;
import com.bugmemory.parse.StackTraceParser;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.StaleFixInfo;
import com.bugmemory.search.SearchStore;
import com.bugmemory.search.StaleFixDetector;
import com.bugmemory.security.AppUserDetails;
import com.bugmemory.security.AppUserRepository;
import com.bugmemory.security.AppUserRepository.AppUserRecord;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.SecurityConfig;
import com.bugmemory.security.UserRegistrationService;
import com.bugmemory.web.RepoCatalogRepository.AuditLogView;
import com.bugmemory.web.RepoCatalogRepository.BugDetailRecord;
import com.bugmemory.web.RepoCatalogRepository.BugSummary;
import com.bugmemory.web.RepoCatalogRepository.IngestionJobView;
import com.bugmemory.web.RepoCatalogRepository.LinkConfidenceStatView;
import com.bugmemory.web.RepoCatalogRepository.RepoCatalogItem;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SpaApiController.class)
@Import({SecurityConfig.class, RedactionService.class, NoiseStripper.class, StackTraceParser.class, UserRegistrationService.class})
@TestPropertySource(properties = {
        "bugmemory.security.api-key=test-api-key",
        "bugmemory.security.admin-password=test-admin-pass"
})
class SpaApiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthenticationManager authenticationManager;

    @MockitoBean
    private RepoCatalogRepository repoCatalogRepository;

    @MockitoBean
    private SearchStore searchStore;

    @MockitoBean
    private StaleFixDetector staleFixDetector;

    @MockitoBean
    private RetrievalEvaluationService evaluationService;

    @MockitoBean
    private AuditLogService auditLogService;

    @MockitoBean
    private AppUserRepository appUserRepository;

    @Test
    void meReturns401WhenUnauthenticatedAndLoginIssuesCookieSession() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());

        AppUserDetails alice = new AppUserDetails(10L, 1L, "alice", "hash", "USER", true);
        when(authenticationManager.authenticate(any())).thenReturn(
                new UsernamePasswordAuthenticationToken(alice, null, alice.getAuthorities())
        );

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"alice","password":"secret"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username", is("alice")))
                .andExpect(jsonPath("$.role", is("USER")));
    }

    @Test
    @WithMockUser(username = "alice", roles = "USER")
    void reposAndBugDetailVerifyCommitUrlsAndBlockNonAdminOverview() throws Exception {
        when(repoCatalogRepository.findAccessibleRepoCatalog(any())).thenReturn(List.of(
                new RepoCatalogItem(1L, "acme/payments", Instant.parse("2026-12-06T10:00:00Z"), 14)
        ));

        mockMvc.perform(get("/api/repos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fullName", is("acme/payments")))
                .andExpect(jsonPath("$[0].bugCount", is(14)));

        when(repoCatalogRepository.findAccessibleBugSummaries(any(), eq(100))).thenReturn(List.of(
                new BugSummary(99L, "acme/payments", 99, "Unsafe URL test", "IllegalStateException",
                        "IllegalStateException|SessionFilter.doFilter", "abcdef1234")
        ));
        mockMvc.perform(get("/api/bugs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].githubNumber", is(99)))
                .andExpect(jsonPath("$[0].repositoryFullName", is("acme/payments")));

        BugDetailRecord unsafeDetail = new BugDetailRecord(
                99L, 1L, "acme/payments", 99, "Unsafe URL test",
                "java.lang.IllegalStateException\n\tat com.acme.SessionFilter.doFilter(SessionFilter.java:42)",
                "IllegalStateException", "IllegalStateException|SessionFilter.doFilter",
                Instant.parse("2026-12-05T10:00:00Z"),
                "abcdef1234", "javascript:alert(1)", "Sanitize",
                new BigDecimal("0.95"), "PR_CLOSING_KEYWORD", List.of("SessionFilter.java"), "+fix"
        );
        when(repoCatalogRepository.findAccessibleBugDetail(any(), eq(99L))).thenReturn(Optional.of(unsafeDetail));
        when(searchStore.findChunksForBugRecord(1L, 99L)).thenReturn(
                List.of(new RetrievedChunk(501L, "FIX_DIFF", "+fix"))
        );
        when(staleFixDetector.detect(anyLong(), any())).thenReturn(StaleFixInfo.fresh());

        mockMvc.perform(get("/api/bugs/99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commitUrlVerified", is(false)))
                .andExpect(jsonPath("$.retrievedChunks[0].chunkId", is(501)));

        mockMvc.perform(get("/api/admin/overview"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminOverviewReturnsTelemetryAndEvaluationForAdmin() throws Exception {
        when(repoCatalogRepository.findRecentJobs(1L, 20)).thenReturn(List.of(
                new IngestionJobView(10L, "acme/payments", "COMPLETED", 25, Instant.now(), null)
        ));
        when(repoCatalogRepository.findLinkConfidenceStats(1L)).thenReturn(List.of(
                new LinkConfidenceStatView("PR_CLOSING_KEYWORD", 12, 0.90)
        ));
        when(repoCatalogRepository.findRecentAuditLogs(1L, 30)).thenReturn(List.of(
                new AuditLogView(1L, Instant.now(), "admin", "INGEST", "REPO", "acme/payments", "COMPLETED")
        ));
        when(evaluationService.evaluateDatabaseFixedBugs(null)).thenReturn(
                new EvaluationReport(0, List.of(), "empty")
        );
        when(repoCatalogRepository.findJobById(1L, 10L)).thenReturn(Optional.of(
                new IngestionJobView(10L, "acme/payments", "COMPLETED", 25, Instant.now(), null)
        ));

        mockMvc.perform(get("/api/admin/overview").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobs[0].status", is("COMPLETED")))
                .andExpect(jsonPath("$.linkConfidenceStats[0].source", is("PR_CLOSING_KEYWORD")))
                .andExpect(jsonPath("$.observability.verifierPassRate", is(1.0)));

        mockMvc.perform(get("/api/ingest/jobs/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("COMPLETED")));
    }

    @Test
    void registerCreatesUserSessionAndEnforcesValidationAndConflicts() throws Exception {
        when(appUserRepository.findByUsername("dev.user")).thenReturn(Optional.empty());
        when(appUserRepository.createUser(eq(1L), eq("dev.user"), any(), eq("USER")))
                .thenReturn(Optional.of(new AppUserRecord(
                        12L, 1L, "dev.user", "bcrypt-hash", "USER", 20000, 0, java.time.LocalDate.now(), true
                )));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"dev.user","password":"StrongPassword1!"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username", is("dev.user")))
                .andExpect(jsonPath("$.role", is("USER")));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"dev.user","password":"short"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"admin","password":"StrongPassword1!"}
                                """))
                .andExpect(status().isConflict());
    }
}
