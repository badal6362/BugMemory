package com.bugmemory.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.bugmemory.redact.RedactionService;
import org.junit.jupiter.api.Test;

class AuditLogServiceTest {

    @Test
    void stripsSecretsAndRawStackTraceFramesBeforeWritingAuditLog() {
        AuditLogRepository repo = mock(AuditLogRepository.class);
        AuditLogService service = new AuditLogService(repo, new RedactionService());

        String rawTraceWithSecret = """
                Failed for user=alice@corp.com token=ghp_1234567890abcdefghij1234567890abcd
                    at com.acme.PaymentService.charge(PaymentService.java:42)
                    at com.acme.OrderController.submit(OrderController.java:19)
                """;

        service.record(7L, "alice", "SEARCH", "REPO", "12", "OK", rawTraceWithSecret);

        verify(repo).insert(
                eq(7L),
                eq("alice"),
                eq("SEARCH"),
                eq("REPO"),
                eq("12"),
                eq("OK"),
                argThat(details -> {
                    assertThat(details).doesNotContain("ghp_1234567890abcdefghij1234567890abcd");
                    assertThat(details).doesNotContain("alice@corp.com");
                    assertThat(details).doesNotContain("PaymentService.java:42");
                    assertThat(details).contains("[REDACTED_TOKEN]");
                    assertThat(details).contains("[REDACTED_EMAIL]");
                    assertThat(details).contains("[TRACE_STRIPPED]");
                    return true;
                })
        );
    }
}
