package com.bugmemory.feedback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bugmemory.parse.NoiseStripper;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.security.AuditLogRepository;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.RepoAuthorizationService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class FeedbackServiceTest {

    @Test
    void recordsFeedbackRejectsDuplicatesAndEnforcesRateLimit() {
        FeedbackRepository repo = mock(FeedbackRepository.class);
        RepoAuthorizationService authz = mock(RepoAuthorizationService.class);
        RedactionService redaction = new RedactionService();
        AuditLogService audit = new AuditLogService(mock(AuditLogRepository.class), redaction);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC);

        FeedbackService service = new FeedbackService(
                repo, authz, redaction, new NoiseStripper(), audit, fixedClock);

        when(repo.findRepoIdForBugRecord(1L, 50L)).thenReturn(Optional.of(10L));
        TenantPrincipal user = new TenantPrincipal(1L, 5L, "alice", "USER");

        var first = TenantContext.runAs(user, () ->
                service.submitFeedback(50L, true, "java.lang.NullPointerException"));
        assertThat(first.recorded()).isTrue();
        verify(authz).assertCanAccessRepo(user, 10L);
        verify(repo).insertFeedback(eq(1L), eq(10L), eq(5L), eq(50L), anyString(), eq(true));

        // Duplicate vote for same bug + query within cooldown throws FeedbackRateLimitException
        assertThatThrownBy(() -> TenantContext.runAs(user, () ->
                service.submitFeedback(50L, true, "java.lang.NullPointerException")))
                .isInstanceOf(FeedbackRateLimitException.class);

        // Distinct queries up to 10 total votes/min succeed; 11th triggers per-minute abuse limit
        for (int i = 1; i <= 8; i++) {
            int idx = i;
            TenantContext.runAs(user, () -> service.submitFeedback(50L, true, "java.lang.Error" + idx));
        }
        assertThatThrownBy(() -> TenantContext.runAs(user, () ->
                service.submitFeedback(50L, true, "java.lang.Error9")))
                .isInstanceOf(FeedbackRateLimitException.class);
    }

    @Test
    void blocksFeedbackOnUnauthorizedRepo() {
        FeedbackRepository repo = mock(FeedbackRepository.class);
        RepoAuthorizationService authz = mock(RepoAuthorizationService.class);
        RedactionService redaction = new RedactionService();
        AuditLogService audit = new AuditLogService(mock(AuditLogRepository.class), redaction);

        FeedbackService service = new FeedbackService(
                repo, authz, redaction, new NoiseStripper(), audit, Clock.systemUTC());

        TenantPrincipal user = new TenantPrincipal(1L, 5L, "alice", "USER");
        when(repo.findRepoIdForBugRecord(1L, 77L)).thenReturn(Optional.of(99L));
        doThrow(new AccessDeniedException("Repository access denied")).when(authz).assertCanAccessRepo(user, 99L);

        assertThatThrownBy(() -> TenantContext.runAs(user, () ->
                service.submitFeedback(77L, true, "java.lang.NullPointerException")))
                .isInstanceOf(AccessDeniedException.class);
    }
}
