package com.bugmemory.web;

import com.bugmemory.explain.ExplainModels.VerifiedExplanationResult;
import com.bugmemory.explain.ExplainerService;
import com.bugmemory.feedback.FeedbackService;
import com.bugmemory.feedback.FeedbackService.FeedbackResult;
import com.bugmemory.ingest.BackgroundIngestionCoordinator;
import com.bugmemory.ingest.GitHubModels.IngestionJobSummary;
import com.bugmemory.parse.ParsedStackTrace;
import com.bugmemory.parse.StackTraceParser;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.HybridSearchService;
import com.bugmemory.search.SearchModels.SearchMatch;
import com.bugmemory.search.SearchModels.SearchRequest;
import com.bugmemory.search.SearchModels.SearchResponse;
import com.bugmemory.security.RepoAuthorizationService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class BugMemoryApiController {

    public record SearchApiRequest(
            @NotBlank @Size(max = 32768) String stackTrace,
            @Size(max = 255) String repository
    ) {
    }

    public record ExplainStreamRequest(
            @NotBlank @Size(max = 32768) String stackTrace,
            long bugRecordId,
            @Size(max = 255) String repository
    ) {
    }

    public record IngestApiRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$") String repository,
            @Size(max = 512) String readOnlyToken
    ) {
    }

    public record FeedbackApiRequest(
            long bugRecordId,
            boolean helpful,
            @Size(max = 32768) String stackTrace
    ) {
    }

    public record PreviewParseResponse(String redactedText, ParsedStackTrace parsedTrace) {
    }

    private final HybridSearchService searchService;
    private final ExplainerService explainerService;
    private final BackgroundIngestionCoordinator ingestionCoordinator;
    private final FeedbackService feedbackService;
    private final RepoCatalogRepository repoCatalogRepository;
    private final RepoAuthorizationService repoAuthorizationService;
    private final RedactionService redactionService;
    private final StackTraceParser stackTraceParser;

    public BugMemoryApiController(
            HybridSearchService searchService,
            ExplainerService explainerService,
            BackgroundIngestionCoordinator ingestionCoordinator,
            FeedbackService feedbackService,
            RepoCatalogRepository repoCatalogRepository,
            RepoAuthorizationService repoAuthorizationService,
            RedactionService redactionService,
            StackTraceParser stackTraceParser
    ) {
        this.searchService = searchService;
        this.explainerService = explainerService;
        this.ingestionCoordinator = ingestionCoordinator;
        this.feedbackService = feedbackService;
        this.repoCatalogRepository = repoCatalogRepository;
        this.repoAuthorizationService = repoAuthorizationService;
        this.redactionService = redactionService;
        this.stackTraceParser = stackTraceParser;
    }

    @PostMapping("/search")
    public SearchResponse search(@Valid @RequestBody SearchApiRequest request) {
        TenantPrincipal principal = TenantContext.current()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context required"));
        String repo = (request.repository() == null || request.repository().isBlank())
                ? null : request.repository().trim();
        if (repo != null) {
            repoCatalogRepository.findRepoIdByFullName(principal.tenantId(), repo)
                    .ifPresent(repoId -> repoAuthorizationService.assertCanAccessRepo(principal, repoId));
        }
        return searchService.search(new SearchRequest(request.stackTrace(), repo));
    }

    @PostMapping(path = "/explain/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamExplanation(@Valid @RequestBody ExplainStreamRequest request) {
        TenantPrincipal principal = TenantContext.current()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context required"));
        SseEmitter emitter = new SseEmitter(30_000L);

        String repo = (request.repository() == null || request.repository().isBlank())
                ? null : request.repository().trim();
        SearchResponse searchResponse = searchService.search(new SearchRequest(request.stackTrace(), repo));
        Optional<SearchMatch> target = searchResponse.matches().stream()
                .filter(m -> m.bugRecordId() == request.bugRecordId())
                .findFirst();

        if (target.isEmpty()) {
            sendSafeEvent(emitter, "result", VerifiedExplanationResult.rejected("Match not in retrieved set"));
            emitter.complete();
            return emitter;
        }

        CompletableFuture.runAsync(() -> TenantContext.runAs(principal, () -> {
            try {
                VerifiedExplanationResult result = explainerService.streamAndVerify(
                        request.stackTrace(),
                        target.get(),
                        statusMsg -> sendSafeEvent(emitter, "progress", Map.of("message", statusMsg))
                );
                sendSafeEvent(emitter, "result", result);
                emitter.complete();
            } catch (Exception ex) {
                sendSafeEvent(emitter, "result", VerifiedExplanationResult.rejected("Verification error"));
                emitter.complete();
            }
        }));
        return emitter;
    }

    @PostMapping("/ingest")
    public ResponseEntity<IngestionJobSummary> ingest(@Valid @RequestBody IngestApiRequest request) {
        TenantPrincipal principal = TenantContext.current()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context required"));
        String[] parts = request.repository().trim().split("/");
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        IngestionJobSummary job = ingestionCoordinator.submitBackgroundJob(
                principal, parts[0].trim(), parts[1].trim(), request.readOnlyToken());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(job);
    }

    @PostMapping("/feedback")
    public ResponseEntity<FeedbackResult> feedback(@Valid @RequestBody FeedbackApiRequest request) {
        FeedbackResult result = feedbackService.submitFeedback(
                request.bugRecordId(),
                request.helpful(),
                request.stackTrace()
        );
        HttpStatus status = result.recorded() ? HttpStatus.OK : HttpStatus.NOT_FOUND;
        return ResponseEntity.status(status).body(result);
    }

    @PostMapping("/preview-parse")
    public PreviewParseResponse previewParse(@Valid @RequestBody SearchApiRequest request) {
        String redacted = redactionService.redact(request.stackTrace());
        ParsedStackTrace parsed = stackTraceParser.parse(redacted);
        return new PreviewParseResponse(redacted, parsed);
    }

    private static void sendSafeEvent(SseEmitter emitter, String eventName, Object data) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException ignored) {
            emitter.complete();
        }
    }
}
