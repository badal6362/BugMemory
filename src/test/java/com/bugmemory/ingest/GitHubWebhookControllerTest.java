package com.bugmemory.ingest;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bugmemory.ingest.GitHubModels.IngestionJobSummary;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.SecurityConfig;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(GitHubWebhookController.class)
@Import({SecurityConfig.class, RedactionService.class})
@TestPropertySource(properties = {
        "bugmemory.github.webhook-secret=super-webhook-secret",
        "bugmemory.security.admin-password=test-admin-pass"
})
class GitHubWebhookControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BackgroundIngestionCoordinator coordinator;

    @MockitoBean
    private AuditLogService auditLogService;

    @Test
    void forgedOrMissingWebhookSignatureIsRejectedWith401() throws Exception {
        byte[] payload = """
                {"repository":{"full_name":"acme/app"}}
                """.getBytes(StandardCharsets.UTF_8);

        mockMvc.perform(post("/api/webhooks/github")
                        .header("X-GitHub-Event", "issues")
                        .header("X-Hub-Signature-256", "sha256=deadbeefdeadbeefdeadbeef")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/webhooks/github")
                        .header("X-GitHub-Event", "issues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized());

        verify(coordinator, never()).submitBackgroundJob(any(), any(), any(), any());
    }

    @Test
    void validWebhookSignatureQueuesBackgroundIngestionJob() throws Exception {
        byte[] payload = """
                {"repository":{"full_name":"acme/app"}}
                """.getBytes(StandardCharsets.UTF_8);
        String validSig = "sha256=" + GitHubWebhookController.computeHmacSha256Hex("super-webhook-secret", payload);

        when(coordinator.submitBackgroundJob(any(), eq("acme"), eq("app"), eq(null)))
                .thenReturn(new IngestionJobSummary(55L, 1L, 10L, "acme/app", "QUEUED", 0, ""));

        mockMvc.perform(post("/api/webhooks/github")
                        .header("X-GitHub-Event", "pull_request")
                        .header("X-Hub-Signature-256", validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is("QUEUED")))
                .andExpect(jsonPath("$.jobId", is(55)));
    }
}
