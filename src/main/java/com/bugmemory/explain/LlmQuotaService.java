package com.bugmemory.explain;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.security.AppUserRepository;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;

/**
 * Enforces per-user daily LLM token quotas and per-request prompt/output token caps.
 */
@Service
public class LlmQuotaService {

    private record DailyUsage(LocalDate date, AtomicInteger tokensUsed) {
    }

    private final AppUserRepository appUserRepository;
    private final AuditLogService auditLogService;
    private final BugMemoryProperties properties;
    private final Map<String, DailyUsage> memoryFallbackQuotas = new ConcurrentHashMap<>();

    public LlmQuotaService(
            AppUserRepository appUserRepository,
            AuditLogService auditLogService,
            BugMemoryProperties properties
    ) {
        this.appUserRepository = appUserRepository;
        this.auditLogService = auditLogService;
        this.properties = properties;
    }

    public String capPromptToTokenBudget(String prompt) {
        if (prompt == null) {
            return "";
        }
        int maxPromptTokens = Math.max(256, properties.ai().maxPromptTokens());
        int maxChars = maxPromptTokens * 4;
        return prompt.length() > maxChars ? prompt.substring(0, maxChars) : prompt;
    }

    public int estimateTokens(String prompt) {
        int inputTokens = prompt == null ? 0 : Math.max(1, (prompt.length() + 3) / 4);
        int maxOutput = Math.max(100, properties.ai().maxOutputTokens());
        return inputTokens + maxOutput;
    }

    public void checkAndConsume(TenantPrincipal principal, String prompt) {
        int estimated = estimateTokens(prompt);
        int maxPrompt = Math.max(256, properties.ai().maxPromptTokens());
        int inputEstimate = prompt == null ? 0 : (prompt.length() + 3) / 4;
        if (inputEstimate > maxPrompt) {
            throw new LlmQuotaException("Prompt exceeds max token cap (" + maxPrompt + ")");
        }

        boolean allowed;
        if (principal.userId() > 0) {
            allowed = appUserRepository.tryConsumeTokens(principal.userId(), estimated);
        } else {
            allowed = consumeFallbackQuota(principal, estimated);
        }

        if (!allowed) {
            auditLogService.record(principal.tenantId(), principal.username(), "LLM_QUOTA_EXCEEDED",
                    "USER", String.valueOf(principal.userId()), "REJECTED",
                    "Daily LLM token quota exceeded");
            throw new LlmQuotaException("Daily LLM token quota exceeded");
        }
    }

    private boolean consumeFallbackQuota(TenantPrincipal principal, int estimated) {
        int dailyLimit = Math.max(1000, properties.ai().dailyTokenQuota());
        String key = principal.tenantId() + ":" + principal.username();
        LocalDate today = LocalDate.now();
        DailyUsage usage = memoryFallbackQuotas.compute(key, (k, existing) -> {
            if (existing == null || !existing.date().equals(today)) {
                return new DailyUsage(today, new AtomicInteger(0));
            }
            return existing;
        });
        while (true) {
            int current = usage.tokensUsed().get();
            if (current + estimated > dailyLimit) {
                return false;
            }
            if (usage.tokensUsed().compareAndSet(current, current + estimated)) {
                return true;
            }
        }
    }
}
