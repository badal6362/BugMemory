package com.bugmemory.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bugmemory.explain.ExplainModels.ExplanationPayload;
import com.bugmemory.explain.ExplainModels.VerifiedExplanationResult;
import com.bugmemory.explain.ExplainerService;
import com.bugmemory.feedback.FeedbackService;
import com.bugmemory.feedback.FeedbackService.FeedbackResult;
import com.bugmemory.ingest.BackgroundIngestionCoordinator;
import com.bugmemory.ingest.GitHubModels.IngestionJobSummary;
import com.bugmemory.parse.NoiseStripper;
import com.bugmemory.parse.ParsedStackTrace;
import com.bugmemory.parse.StackTraceParser;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.HybridSearchService;
import com.bugmemory.search.SearchModels.MatchedSignals;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.search.SearchModels.SearchMatch;
import com.bugmemory.search.SearchModels.SearchRequest;
import com.bugmemory.search.SearchModels.SearchResponse;
import com.bugmemory.search.SearchModels.StaleFixInfo;
import com.bugmemory.security.RepoAuthorizationService;
import com.bugmemory.security.SecurityConfig;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(BugMemoryApiController.class)
@Import({SecurityConfig.class, RedactionService.class, NoiseStripper.class, StackTraceParser.class})
@TestPropertySource(properties = {
        "bugmemory.security.api-key=test-api-key",
        "bugmemory.security.admin-password=test-admin-pass"
})
class BugMemoryApiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HybridSearchService searchService;

    @MockitoBean
    private ExplainerService explainerService;

    @MockitoBean
    private BackgroundIngestionCoordinator ingestionCoordinator;

    @MockitoBean
    private FeedbackService feedbackService;

    @MockitoBean
    private RepoCatalogRepository repoCatalogRepository;

    @MockitoBean
    private RepoAuthorizationService repoAuthorizationService;

    @Test
    void unauthenticatedApiSearchReturns401() throws Exception {
        mockMvc.perform(post("/api/search")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"stackTrace":"java.lang.NullPointerException"}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/search")
                        .header("X-API-Key", "wrong-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"stackTrace":"java.lang.NullPointerException"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiKeyAllowsSearchAndChecksRepoAuthorization() throws Exception {
        when(repoCatalogRepository.findRepoIdByFullName(1L, "acme/payments")).thenReturn(Optional.of(9L));
        when(searchService.search(any(SearchRequest.class))).thenReturn(
                new SearchResponse(
                        new ParsedStackTrace("NullPointerException", "NullPointerException",
                                List.of("NullPointerException"), "boom", List.of(), List.of(),
                                List.of(), List.of(), "NullPointerException", "NullPointerException boom"),
                        List.of(),
                        true,
                        "No similar bug found."
                )
        );

        mockMvc.perform(post("/api/search")
                        .header("X-API-Key", "test-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"stackTrace":"java.lang.NullPointerException","repository":"acme/payments"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weakMatch", is(true)))
                .andExpect(jsonPath("$.statusMessage", is("No similar bug found.")));

        verify(repoAuthorizationService).assertCanAccessRepo(any(), eq(9L));
    }

    @Test
    @WithMockUser(username = "alice", roles = "USER")
    void apiIngestRejectsRegularUserWith403() throws Exception {
        mockMvc.perform(post("/api/ingest")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"repository":"acme/payments"}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void apiIngestAcceptsAdminWith202() throws Exception {
        when(ingestionCoordinator.submitBackgroundJob(any(), eq("acme"), eq("payments"), any()))
                .thenReturn(new IngestionJobSummary(88L, 1L, 1L, "acme/payments", "QUEUED", 0, null));

        mockMvc.perform(post("/api/ingest")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"repository":"acme/payments"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.jobId", is(88)))
                .andExpect(jsonPath("$.status", is("QUEUED")));
    }

    @Test
    @WithMockUser(username = "alice", roles = "USER")
    void previewParseRedactsSecretsBeforeReturningTraceSignature() throws Exception {
        mockMvc.perform(post("/api/preview-parse")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "stackTrace": "java.lang.IllegalStateException: user alice@acme.com token ghp_1234567890abcdefghijklmnopqrstuvwx\\n\\tat com.acme.auth.TokenClient.exchange(TokenClient.java:42)"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.redactedText", containsString("[REDACTED_TOKEN]")))
                .andExpect(jsonPath("$.redactedText", containsString("[REDACTED_EMAIL]")))
                .andExpect(jsonPath("$.redactedText", not(containsString("ghp_1234567890"))))
                .andExpect(jsonPath("$.parsedTrace.traceSignature",
                        is("IllegalStateException|TokenClient.exchange")));
    }

    @Test
    @WithMockUser(username = "alice", roles = "USER")
    void explainStreamEmitsProgressAndVerifiedOrFallbackResult() throws Exception {
        SearchMatch match = new SearchMatch(
                55L, 1L, "acme/payments", 9, "Null discount",
                "NullPointerException|PricingService.calc", 15L,
                "deadbeef12",
                "https://github.com/acme/payments/commit/deadbeef12",
                "Check null rule",
                List.of("PricingService.java"),
                "+if (rule == null) return 0;",
                new BigDecimal("1.00"),
                0.045,
                new MatchedSignals(1, 1, 1, 0.045, 0.0, true),
                StaleFixInfo.fresh(),
                List.of(new RetrievedChunk(701L, "FIX_DIFF", "+if (rule == null) return 0;"))
        );

        when(searchService.search(any(SearchRequest.class))).thenReturn(
                new SearchResponse(
                        new ParsedStackTrace("NullPointerException", "NullPointerException",
                                List.of("NullPointerException"), "null", List.of(), List.of(),
                                List.of(), List.of(), "NullPointerException|PricingService.calc", "NPE"),
                        List.of(match),
                        false,
                        "Matched"
                )
        );
        when(explainerService.streamAndVerify(any(), eq(match), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<String> listener = invocation.getArgument(2);
            listener.accept("Verifying citations");
            return VerifiedExplanationResult.verified(new ExplanationPayload(
                    "Added null guard for discount rule.",
                    "Unchecked null discount rule",
                    "Returned zero when rule is null",
                    List.of(701L),
                    "https://github.com/acme/payments/commit/deadbeef12"
            ));
        });

        MvcResult mvcResult = mockMvc.perform(post("/api/explain/stream")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"stackTrace":"java.lang.NullPointerException","bugRecordId":55}
                                """))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("event:progress")))
                .andExpect(content().string(containsString("Verifying citations")))
                .andExpect(content().string(containsString("event:result")))
                .andExpect(content().string(containsString("\"verified\":true")))
                .andExpect(content().string(containsString("701")));
    }

    @Test
    @WithMockUser(username = "alice", roles = "USER")
    void feedbackEndpointDelegatesAndReturnsRecordedStatus() throws Exception {
        when(feedbackService.submitFeedback(55L, true, "NPE"))
                .thenReturn(new FeedbackResult(55L, true, true, "Recorded"));

        mockMvc.perform(post("/api/feedback")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"bugRecordId":55,"helpful":true,"stackTrace":"NPE"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recorded", is(true)));
    }
}
