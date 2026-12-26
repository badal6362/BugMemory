package com.bugmemory.feedback;

import com.bugmemory.parse.NoiseStripper;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.RepoAuthorizationService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Records "Did this help?" feedback per query and bug record with
 * duplicate-vote protection and per-user rate limiting against abuse.
 */
@Service
public class FeedbackService {

    public record FeedbackResult(long bugRecordId, boolean helpful, boolean recorded, String message) {
    }

    private record MinuteBucket(long minute, AtomicInteger count) {
    }

    private static final int MAX_VOTES_PER_MINUTE = 10;

    private final FeedbackRepository feedbackRepository;
    private final RepoAuthorizationService repoAuthorizationService;
    private final RedactionService redactionService;
    private final NoiseStripper noiseStripper;
    private final AuditLogService auditLogService;
    private final Clock clock;
    private final Map<String, MinuteBucket> userMinuteCounts = new ConcurrentHashMap<>();
    private final Map<String, Long> recentVoteTimestamps = new ConcurrentHashMap<>();

    @Autowired
    public FeedbackService(
            FeedbackRepository feedbackRepository,
            RepoAuthorizationService repoAuthorizationService,
            RedactionService redactionService,
            NoiseStripper noiseStripper,
            AuditLogService auditLogService
    ) {
        this(feedbackRepository, repoAuthorizationService, redactionService, noiseStripper,
                auditLogService, Clock.systemUTC());
    }

    FeedbackService(
            FeedbackRepository feedbackRepository,
            RepoAuthorizationService repoAuthorizationService,
            RedactionService redactionService,
            NoiseStripper noiseStripper,
            AuditLogService auditLogService,
            Clock clock
    ) {
        this.feedbackRepository = feedbackRepository;
        this.repoAuthorizationService = repoAuthorizationService;
        this.redactionService = redactionService;
        this.noiseStripper = noiseStripper;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public FeedbackResult submitFeedback(long bugRecordId, boolean helpful, String rawStackTrace) {
        TenantPrincipal principal = TenantContext.current()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context required"));

        enforceRateLimit(principal);

        Optional<Long> repoId = feedbackRepository.findRepoIdForBugRecord(principal.tenantId(), bugRecordId);
        if (repoId.isEmpty()) {
            return new FeedbackResult(bugRecordId, helpful, false, "Referenced bug record not found.");
        }

        repoAuthorizationService.assertCanAccessRepo(principal, repoId.get());

        String queryFingerprint = fingerprint(rawStackTrace);
        String voteKey = principal.tenantId() + ":" + principal.username() + ":" + bugRecordId + ":" + queryFingerprint;
        long nowSeconds = clock.instant().getEpochSecond();
        Long previousVote = recentVoteTimestamps.putIfAbsent(voteKey, nowSeconds);
        if (previousVote != null && (nowSeconds - previousVote) < 300L) {
            throw new FeedbackRateLimitException("Duplicate feedback vote for the same query within cooldown window");
        }
        recentVoteTimestamps.put(voteKey, nowSeconds);

        feedbackRepository.insertFeedback(
                principal.tenantId(),
                repoId.get(),
                principal.userId(),
                bugRecordId,
                queryFingerprint,
                helpful
        );

        auditLogService.record(principal.tenantId(), principal.username(), "FEEDBACK_RECORDED",
                "BUG_RECORD", String.valueOf(bugRecordId), "OK", "helpful=" + helpful);

        return new FeedbackResult(bugRecordId, helpful, true, "Feedback recorded for ranking.");
    }

    public String fingerprint(String rawStackTrace) {
        String redacted = redactionService.redact(rawStackTrace == null ? "" : rawStackTrace);
        String cleaned = noiseStripper.stripTraceNoise(redacted);
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(cleaned.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private void enforceRateLimit(TenantPrincipal principal) {
        long currentMinute = clock.instant().getEpochSecond() / 60L;
        String userKey = principal.tenantId() + ":" + principal.username();
        MinuteBucket bucket = userMinuteCounts.compute(userKey, (k, existing) -> {
            if (existing == null || existing.minute() != currentMinute) {
                return new MinuteBucket(currentMinute, new AtomicInteger(1));
            }
            existing.count().incrementAndGet();
            return existing;
        });
        if (bucket.count().get() > MAX_VOTES_PER_MINUTE) {
            auditLogService.record(principal.tenantId(), principal.username(), "FEEDBACK_RATE_LIMITED",
                    "FEEDBACK", userKey, "REJECTED", "Exceeded feedback votes per minute");
            throw new FeedbackRateLimitException("Feedback rate limit exceeded");
        }
    }
}
