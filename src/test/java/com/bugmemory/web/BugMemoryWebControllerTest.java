package com.bugmemory.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bugmemory.explain.LlmProvider;
import com.bugmemory.feedback.FeedbackService;
import com.bugmemory.feedback.FeedbackService.FeedbackResult;
import com.bugmemory.ingest.BackgroundIngestionCoordinator;
import com.bugmemory.ingest.GitHubModels.IngestionJobSummary;
import com.bugmemory.parse.ParsedStackTrace;
import com.bugmemory.parse.ParsedStackTrace.StackFrame;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.EmbeddingProvider;
import com.bugmemory.search.HybridSearchService;
import com.bugmemory.search.SearchModels.MatchedSignals;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.SearchMatch;
import com.bugmemory.search.SearchModels.SearchRequest;
import com.bugmemory.search.SearchModels.SearchResponse;
import com.bugmemory.search.SearchModels.StaleFixInfo;
import com.bugmemory.security.AppUserRepository;
import com.bugmemory.security.AppUserRepository.AppUserRecord;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.RepoAuthorizationService;
import com.bugmemory.security.SecurityConfig;
import com.bugmemory.security.UserRegistrationService;
import com.bugmemory.web.RepoCatalogRepository.BugSummary;
import com.bugmemory.web.RepoCatalogRepository.RepoSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(BugMemoryWebController.class)
@Import({SecurityConfig.class, RedactionService.class, UserRegistrationService.class})
@TestPropertySource(properties = {
        "bugmemory.security.max-stack-trace-chars=32768",
        "bugmemory.security.admin-password=test-admin-pass"
})
class BugMemoryWebControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HybridSearchService searchService;

    @MockitoBean
    private BackgroundIngestionCoordinator ingestionCoordinator;

    @MockitoBean
    private FeedbackService feedbackService;

    @MockitoBean
    private RepoCatalogRepository repoCatalogRepository;

    @MockitoBean
    private RepoAuthorizationService repoAuthorizationService;

    @MockitoBean
    private LlmProvider llmProvider;

    @MockitoBean
    private EmbeddingProvider embeddingProvider;

    @MockitoBean
    private AppUserRepository appUserRepository;

    @MockitoBean
    private AuditLogService auditLogService;

    @Test
    void unauthenticatedHomeRedirectsToLoginAndLoginSetsStrictCsp() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", containsString("script-src 'self'")))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(content().string(containsString("Sign In to Workspace")));
    }

    @Test
    @WithMockUser(username = "alice", roles = "USER")
    void authenticatedDashboardEscapesUntrustedBugTitles() throws Exception {
        when(repoCatalogRepository.findAccessibleRepos(any())).thenReturn(List.of(
                new RepoSummary(1L, "acme/payments", Instant.parse("2026-01-10T00:00:00Z"))
        ));
        when(repoCatalogRepository.findAccessibleBugSummaries(any(), anyInt())).thenReturn(List.of(
                new BugSummary(10L, "acme/payments", 42,
                        "<script>alert('xss')</script> NPE",
                        "NullPointerException",
                        "NullPointerException|PricingService.calc",
                        "abcdef1")
        ));
        when(llmProvider.isEnabled()).thenReturn(true);
        when(embeddingProvider.isEnabled()).thenReturn(true);

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;script&gt;alert(&#39;xss&#39;)&lt;/script&gt; NPE")))
                .andExpect(content().string(not(containsString("<script>alert('xss')</script>"))))
                .andExpect(content().string(containsString("acme/payments")));
    }

    @Test
    @WithMockUser(username = "alice", roles = "USER")
    void searchRendersStaleFixWarningAndSuppressesUnsafeCommitUrl() throws Exception {
        when(repoCatalogRepository.findAccessibleRepos(any())).thenReturn(List.of(
                new RepoSummary(1L, "acme/payments", Instant.parse("2026-01-10T00:00:00Z"))
        ));
        when(repoCatalogRepository.findAccessibleBugSummaries(any(), anyInt())).thenReturn(List.of());
        when(repoCatalogRepository.findRepoIdByFullName(1L, "acme/payments")).thenReturn(Optional.of(1L));
        when(llmProvider.isEnabled()).thenReturn(false);

        ParsedStackTrace parsed = new ParsedStackTrace(
                "java.lang.NullPointerException",
                "NullPointerException",
                List.of("java.lang.NullPointerException"),
                "rule is null",
                List.of(),
                List.of(new StackFrame("com.acme.PricingService", "PricingService", "calc", "PricingService.java", 42, true)),
                List.of("PricingService"),
                List.of("calc"),
                "NullPointerException|PricingService.calc",
                "NullPointerException PricingService calc"
        );

        SearchMatch safeMatch = new SearchMatch(
                101L, 1L, "acme/payments", 42, "Null check for discount rule",
                "NullPointerException|PricingService.calc", 11L,
                "abcdef123456",
                "https://github.com/acme/payments/commit/abcdef123456",
                "Guard null discount rule",
                List.of("src/main/java/com/acme/PricingService.java"),
                "@@ -10,1 +10,2 @@\n+if (rule == null) return 0;",
                new BigDecimal("0.95"),
                0.052,
                new MatchedSignals(1, 1, 2, 0.050, 0.002, true),
                new StaleFixInfo(true, 2, List.of("src/main/java/com/acme/PricingService.java"),
                        "2 newer fixes touched PricingService.java"),
                List.of(new RetrievedChunk(501L, "FIX_DIFF", "+if (rule == null) return 0;"))
        );

        SearchMatch unsafeUrlMatch = new SearchMatch(
                102L, 1L, "acme/payments", 43, "Secondary pricing issue",
                "NullPointerException|CartController.checkout", 12L,
                "123456abcdef",
                "javascript:alert(1)",
                "Unsafe URL test fixture",
                List.of(),
                "",
                new BigDecimal("0.90"),
                0.031,
                new MatchedSignals(null, 2, null, 0.031, 0.0, false),
                StaleFixInfo.fresh(),
                List.of()
        );

        when(searchService.search(any(SearchRequest.class))).thenReturn(
                new SearchResponse(parsed, List.of(safeMatch, unsafeUrlMatch), false, "Found 2 matches")
        );

        mockMvc.perform(post("/search")
                        .with(csrf())
                        .param("repository", "acme/payments")
                        .param("stackTrace", "java.lang.NullPointerException at com.acme.PricingService.calc(PricingService.java:42)"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Stale Fix Warning:")))
                .andExpect(content().string(containsString("2 newer fixes touched PricingService.java")))
                .andExpect(content().string(containsString("https://github.com/acme/payments/commit/abcdef123456")))
                .andExpect(content().string(containsString("Unverified commit link suppressed")))
                .andExpect(content().string(not(containsString("href=\"javascript:alert(1)\""))));

        verify(repoAuthorizationService).assertCanAccessRepo(any(), eq(1L));
    }

    @Test
    @WithMockUser(username = "alice", roles = "USER")
    void postWithoutCsrfIsRejectedWith403() throws Exception {
        mockMvc.perform(post("/search").param("stackTrace", "NPE"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "alice", roles = "USER")
    void ingestPostRequiresAdminRole() throws Exception {
        mockMvc.perform(post("/ingest")
                        .with(csrf())
                        .param("repoSlug", "acme/payments"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminCanQueueBackgroundIngestionAndUsersCanSubmitFeedback() throws Exception {
        when(repoCatalogRepository.findAccessibleRepos(any())).thenReturn(List.of());
        when(repoCatalogRepository.findAccessibleBugSummaries(any(), anyInt())).thenReturn(List.of());
        when(ingestionCoordinator.submitBackgroundJob(any(), eq("acme"), eq("payments"), any()))
                .thenReturn(new IngestionJobSummary(77L, 1L, 1L, "acme/payments", "QUEUED", 0, null));
        when(feedbackService.submitFeedback(101L, true, "NPE"))
                .thenReturn(new FeedbackResult(101L, true, true, "Feedback recorded."));

        mockMvc.perform(post("/ingest")
                        .with(csrf())
                        .param("repoSlug", "acme/payments"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Queued Job #")))
                .andExpect(content().string(containsString("acme/payments [QUEUED]")));

        mockMvc.perform(post("/feedback")
                        .with(csrf())
                        .param("bugRecordId", "101")
                        .param("helpful", "true")
                        .param("stackTrace", "NPE"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Feedback recorded.")));
    }

    @Test
    void registerPageAndFormCreateNewDeveloperAccount() throws Exception {
        mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Create Account")));

        when(appUserRepository.findByUsername("new.engineer")).thenReturn(Optional.empty());
        when(appUserRepository.createUser(eq(1L), eq("new.engineer"), any(), eq("USER")))
                .thenReturn(Optional.of(new AppUserRecord(
                        25L, 1L, "new.engineer", "bcrypt-hash", "USER", 20000, 0, java.time.LocalDate.now(), true
                )));

        mockMvc.perform(post("/register")
                        .with(csrf())
                        .param("username", "new.engineer")
                        .param("password", "SecurePass123!")
                        .param("confirmPassword", "SecurePass123!"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
    }
}
