package com.bugmemory.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bugmemory.redact.RedactionService;
import org.junit.jupiter.api.Test;

class StackTraceParserTest {

    private final StackTraceParser parser = new StackTraceParser(
            new NoiseStripper(), new RedactionService(), 4096);

    @Test
    void buildsCanonicalTraceSignatureWithoutLineNumbersOrLibraryFramesAndRedactsSecrets() {
        String traceV1 = """
                2026-12-06T10:00:00.123Z ERROR [http-nio-8080-exec-2] traceId=req-111 user=alice@corp.com
                java.lang.IllegalStateException: Order 9876543 failed token=ghp_1234567890abcdefghij1234567890abcd
                    at org.springframework.web.servlet.FrameworkServlet.service(FrameworkServlet.java:885)
                    at com.acme.billing.PaymentService$Validator.validate(PaymentService.java:41)
                    at com.acme.billing.BillingFacade.charge(BillingFacade.java:78)
                    at com.acme.web.OrderController.submit(OrderController.java:19)
                    at com.acme.filter.AuditFilter.doFilter(AuditFilter.java:33)
                    at com.acme.filter.AuthFilter.doFilter(AuthFilter.java:51)
                    at com.acme.ExtraSixthFrame.ignored(ExtraSixthFrame.java:12)
                    at java.base/java.lang.Thread.run(Thread.java:1583)
                """;

        String traceV2DifferentLinesAndNoise = """
                2026-12-06T18:45:00Z ERROR [http-nio-8080-exec-9] correlationId=550e8400-e29b-41d4-a716-446655440000
                java.lang.IllegalStateException: Order 1112223 failed token=ghp_zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz
                    at org.apache.catalina.core.StandardWrapperValve.invoke(StandardWrapperValve.java:165)
                    at com.acme.billing.PaymentService.validate(PaymentService.java:99)
                    at com.acme.billing.BillingFacade.charge(BillingFacade.java:120)
                    at com.acme.web.OrderController.submit(OrderController.java:44)
                    at com.acme.filter.AuditFilter.doFilter(AuditFilter.java:60)
                    at com.acme.filter.AuthFilter.doFilter(AuthFilter.java:88)
                    at java.base/java.lang.Thread.run(Thread.java:1583)
                """;

        ParsedStackTrace parsed1 = parser.parseAndValidate(traceV1);
        ParsedStackTrace parsed2 = parser.parseAndValidate(traceV2DifferentLinesAndNoise);

        assertThat(parsed1.traceSignature()).isEqualTo(
                "IllegalStateException|PaymentService.validate|BillingFacade.charge|OrderController.submit|AuditFilter.doFilter|AuthFilter.doFilter");
        assertThat(parsed1.traceSignature()).isEqualTo(parsed2.traceSignature());
        assertThat(parsed1.traceSignature()).doesNotContain("41").doesNotContain("FrameworkServlet").doesNotContain("ExtraSixthFrame");
        assertThat(parsed1.normalizedMessage())
                .doesNotContain("alice@corp.com")
                .doesNotContain("ghp_1234567890")
                .doesNotContain("9876543")
                .contains("[REDACTED_TOKEN]")
                .contains("<NUM>");
    }

    @Test
    void extractsSignatureFromMarkdownQuotedIssueBodyAndEnforcesSizeLimits() {
        String markdownIssue = """
                Hit this on prod:
                > java.lang.NullPointerException: card was null
                >     at com.acme.BillingService.charge(BillingService.java:84)
                """;

        var sig = parser.extractSignature(markdownIssue);
        assertThat(sig.exceptionType()).isEqualTo("NullPointerException");
        assertThat(sig.traceSignature()).isEqualTo("NullPointerException|BillingService.charge");

        assertThatThrownBy(() -> parser.parseAndValidate("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parseAndValidate("x".repeat(5000)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maximum length");
    }
}
