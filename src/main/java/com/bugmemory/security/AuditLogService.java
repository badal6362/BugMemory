package com.bugmemory.security;

import com.bugmemory.redact.RedactionService;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Records security and operational audit events without ever storing or
 * logging raw stack traces, secrets, or personal data.
 */
@Service
public class AuditLogService {

    private static final Logger auditLog = LoggerFactory.getLogger("SECURITY_AUDIT");
    private static final int MAX_DETAILS_CHARS = 200;
    private static final Pattern STACK_FRAME_FRAGMENT = Pattern.compile("(?m)^\\s*at\\s+[\\w$.]+\\([^)]*\\).*$");

    private final AuditLogRepository auditLogRepository;
    private final RedactionService redactionService;

    public AuditLogService(AuditLogRepository auditLogRepository, RedactionService redactionService) {
        this.auditLogRepository = auditLogRepository;
        this.redactionService = redactionService;
    }

    public void record(
            long tenantId,
            String actorUsername,
            String action,
            String targetType,
            String targetId,
            String outcome,
            String rawDetails
    ) {
        String safeActor = sanitizeIdentifier(actorUsername, "anonymous");
        String safeAction = sanitizeIdentifier(action, "UNKNOWN");
        String safeOutcome = sanitizeIdentifier(outcome, "UNKNOWN");
        String safeDetails = sanitizeDetails(rawDetails);

        auditLog.info("tenant={} actor={} action={} targetType={} targetId={} outcome={}",
                tenantId, safeActor, safeAction, targetType, targetId, safeOutcome);

        auditLogRepository.insert(
                tenantId,
                safeActor,
                safeAction,
                targetType,
                targetId,
                safeOutcome,
                safeDetails
        );
    }

    private String sanitizeDetails(String rawDetails) {
        if (rawDetails == null || rawDetails.isBlank()) {
            return "";
        }
        String withoutFrames = STACK_FRAME_FRAGMENT.matcher(rawDetails).replaceAll("[TRACE_STRIPPED]");
        String redacted = redactionService.redact(withoutFrames)
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replaceAll("\\s{2,}", " ")
                .trim();
        return redacted.length() > MAX_DETAILS_CHARS
                ? redacted.substring(0, MAX_DETAILS_CHARS)
                : redacted;
    }

    private static String sanitizeIdentifier(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String cleaned = value.replaceAll("[^A-Za-z0-9_.:@-]", "_");
        return cleaned.length() > 120 ? cleaned.substring(0, 120) : cleaned;
    }
}
