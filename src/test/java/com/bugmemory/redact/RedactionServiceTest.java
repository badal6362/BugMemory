package com.bugmemory.redact;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RedactionServiceTest {

    private final RedactionService redactionService = new RedactionService();

    @Test
    void redactsAllSecretTypesAndPersonalDataWhileKeepingStackFrames() {
        String raw = """
                2026-12-06 10:00:00 ERROR User alice.smith@example.com from 10.20.30.40 failed
                Authorization: Bearer superSecretToken1234567890
                X-API-Key: apiKeyHeaderSecret9988
                token=ghp_1234567890abcdefghij1234567890abcd
                aws=AKIAIOSFODNN7EXAMPLE
                openai=sk-proj-abcdefghijklmnopqrstuvwxyz123456
                gcp=AIzaSyDaGmWKa4JsXZ-HjGw7ISLn_3namBG6F-test
                jwt=eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U
                db=jdbc:postgresql://admin:myS3cr3tPass@db.internal:5432/app
                api_key="my-secret-value"
                -----BEGIN RSA PRIVATE KEY-----
                MIIBOgIBAAJBALeFakeKeyMaterial
                -----END RSA PRIVATE KEY-----
                java.lang.NullPointerException: Cannot invoke "User.getId()" because "user" is null
                    at com.example.service.UserService.loadProfile(UserService.java:42)
                """;

        String redacted = redactionService.redact(raw);

        assertThat(redacted)
                .doesNotContain("alice.smith@example.com")
                .doesNotContain("10.20.30.40")
                .doesNotContain("superSecretToken1234567890")
                .doesNotContain("apiKeyHeaderSecret9988")
                .doesNotContain("ghp_1234567890abcdefghij1234567890abcd")
                .doesNotContain("AKIAIOSFODNN7EXAMPLE")
                .doesNotContain("sk-proj-abcdefghijklmnopqrstuvwxyz123456")
                .doesNotContain("AIzaSyDaGmWKa4JsXZ-HjGw7ISLn_3namBG6F-test")
                .doesNotContain("dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U")
                .doesNotContain("myS3cr3tPass")
                .doesNotContain("my-secret-value")
                .doesNotContain("MIIBOgIBAAJBALeFakeKeyMaterial");

        assertThat(redacted)
                .contains("[REDACTED_EMAIL]")
                .contains("[REDACTED_IP]")
                .contains("[REDACTED_AUTH]")
                .contains("[REDACTED_TOKEN]")
                .contains("[REDACTED_AWS_KEY]")
                .contains("[REDACTED_API_KEY]")
                .contains("[REDACTED_JWT]")
                .contains("[REDACTED_CREDENTIALS]")
                .contains("[REDACTED_SECRET]")
                .contains("[REDACTED_PRIVATE_KEY]")
                .contains("at com.example.service.UserService.loadProfile(UserService.java:42)");
    }
}
