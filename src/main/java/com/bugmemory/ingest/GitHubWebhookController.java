package com.bugmemory.ingest;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Receives GitHub webhooks, verifies {@code X-Hub-Signature-256} HMAC-SHA256
 * signatures in constant time, and queues background incremental ingestion.
 */
@RestController
@RequestMapping("/api/webhooks")
public class GitHubWebhookController {

    private static final Set<String> SUPPORTED_EVENTS = Set.of("issues", "pull_request", "push");

    private final BugMemoryProperties properties;
    private final BackgroundIngestionCoordinator coordinator;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    public GitHubWebhookController(
            BugMemoryProperties properties,
            BackgroundIngestionCoordinator coordinator,
            AuditLogService auditLogService,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.coordinator = coordinator;
        this.auditLogService = auditLogService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/github")
    public ResponseEntity<Map<String, Object>> handleWebhook(
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signatureHeader,
            @RequestHeader(value = "X-GitHub-Event", required = false) String eventType,
            @RequestBody byte[] rawBody
    ) {
        String secret = properties.github().webhookSecret();
        if (secret == null || secret.isBlank() || !isValidSignature(secret, rawBody, signatureHeader)) {
            auditLogService.record(1L, "github-webhook", "WEBHOOK_REJECTED", "WEBHOOK",
                    eventType == null ? "unknown" : eventType, "UNAUTHORIZED", "Invalid or missing HMAC signature");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid webhook signature"));
        }

        if (eventType == null || !SUPPORTED_EVENTS.contains(eventType)) {
            return ResponseEntity.ok(Map.of("status", "ignored", "event", String.valueOf(eventType)));
        }

        JsonNode root = objectMapper.readTree(new String(rawBody, StandardCharsets.UTF_8));
        String fullName = root.path("repository").path("full_name").asString("");
        String[] parts = fullName.split("/");
        if (parts.length != 2) {
            return ResponseEntity.badRequest().body(Map.of("error", "Missing valid repository.full_name"));
        }

        var job = coordinator.submitBackgroundJob(
                new TenantPrincipal(1L, 0L, "github-webhook", "ADMIN"),
                parts[0],
                parts[1],
                null
        );
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(Map.of("status", job.status(), "jobId", job.jobId(), "repository", job.repoFullName()));
    }

    public static boolean isValidSignature(String secret, byte[] payload, String signatureHeader) {
        if (secret == null || secret.isBlank() || payload == null || signatureHeader == null) {
            return false;
        }
        if (!signatureHeader.startsWith("sha256=")) {
            return false;
        }
        String expectedHex = computeHmacSha256Hex(secret, payload);
        String providedHex = signatureHeader.substring("sha256=".length()).trim();
        return MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.UTF_8),
                providedHex.toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    public static String computeHmacSha256Hex(String secret, byte[] payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(payload);
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 unavailable", ex);
        }
    }
}
