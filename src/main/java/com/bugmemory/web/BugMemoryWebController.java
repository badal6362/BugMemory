package com.bugmemory.web;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.explain.LlmProvider;
import com.bugmemory.feedback.FeedbackRateLimitException;
import com.bugmemory.feedback.FeedbackService;
import com.bugmemory.feedback.FeedbackService.FeedbackResult;
import com.bugmemory.ingest.BackgroundIngestionCoordinator;
import com.bugmemory.ingest.GitHubModels.IngestionJobSummary;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.search.EmbeddingProvider;
import com.bugmemory.search.HybridSearchService;
import com.bugmemory.search.SearchModels.SearchRequest;
import com.bugmemory.search.SearchModels.SearchResponse;
import com.bugmemory.security.RepoAuthorizationService;
import com.bugmemory.security.TenantContext;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import com.bugmemory.security.UserRegistrationService;
import com.bugmemory.web.RepoCatalogRepository.BugSummary;
import com.bugmemory.web.RepoCatalogRepository.RepoSummary;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class BugMemoryWebController {

    private static final Pattern SAFE_GITHUB_COMMIT_URL = Pattern.compile(
            "^https://github\\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/commit/[0-9a-fA-F]{6,40}$"
    );

    public record UiHelper() {
        public boolean isSafeCommitUrl(String url) {
            return url != null && SAFE_GITHUB_COMMIT_URL.matcher(url).matches();
        }

        public int scorePercent(double score) {
            return (int) Math.round(Math.max(0.0, Math.min(1.0, score * 12.0)) * 100.0);
        }
    }

    private final HybridSearchService searchService;
    private final BackgroundIngestionCoordinator ingestionCoordinator;
    private final FeedbackService feedbackService;
    private final RepoCatalogRepository repoCatalogRepository;
    private final RepoAuthorizationService repoAuthorizationService;
    private final RedactionService redactionService;
    private final LlmProvider llmProvider;
    private final EmbeddingProvider embeddingProvider;
    private final BugMemoryProperties properties;
    private final Optional<UserRegistrationService> userRegistrationService;

    public BugMemoryWebController(
            HybridSearchService searchService,
            BackgroundIngestionCoordinator ingestionCoordinator,
            FeedbackService feedbackService,
            RepoCatalogRepository repoCatalogRepository,
            RepoAuthorizationService repoAuthorizationService,
            RedactionService redactionService,
            LlmProvider llmProvider,
            EmbeddingProvider embeddingProvider,
            BugMemoryProperties properties,
            ObjectProvider<UserRegistrationService> registrationServiceProvider
    ) {
        this.searchService = searchService;
        this.ingestionCoordinator = ingestionCoordinator;
        this.feedbackService = feedbackService;
        this.repoCatalogRepository = repoCatalogRepository;
        this.repoAuthorizationService = repoAuthorizationService;
        this.redactionService = redactionService;
        this.llmProvider = llmProvider;
        this.embeddingProvider = embeddingProvider;
        this.properties = properties;
        this.userRegistrationService = Optional.ofNullable(registrationServiceProvider.getIfAvailable());
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/register")
    public String registerForm() {
        return "register";
    }

    @PostMapping("/register")
    public String registerSubmit(
            @RequestParam("username") String username,
            @RequestParam("password") String password,
            @RequestParam(value = "confirmPassword", required = false) String confirmPassword,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model
    ) {
        String safeUser = username == null ? "" : username.trim();
        model.addAttribute("username", safeUser);
        if (confirmPassword != null && !confirmPassword.equals(password)) {
            model.addAttribute("registerError", "Passwords do not match.");
            return "register";
        }
        if (userRegistrationService.isEmpty()) {
            model.addAttribute("registerError", "Registration service is currently unavailable.");
            return "register";
        }
        var result = userRegistrationService.get().registerUser(safeUser, password, request, response);
        if (!result.success()) {
            model.addAttribute("registerError", result.errorMessage());
            return "register";
        }
        return "redirect:/";
    }

    @GetMapping("/")
    public String home(Model model) {
        populateDefaults(model, "", "", "search");
        return "index";
    }

    @PostMapping("/search")
    public String search(
            @RequestParam("stackTrace") String stackTrace,
            @RequestParam(value = "repository", required = false) String repository,
            Model model
    ) {
        TenantPrincipal principal = currentPrincipal();
        String repoFilter = repository == null ? "" : repository.trim();
        String safeTrace = boundStackTrace(stackTrace);
        populateDefaults(model, repoFilter, safeTrace, "search");

        if (!repoFilter.isEmpty()) {
            repoCatalogRepository.findRepoIdByFullName(principal.tenantId(), repoFilter)
                    .ifPresent(repoId -> repoAuthorizationService.assertCanAccessRepo(principal, repoId));
        }

        SearchResponse searchResponse = searchService.search(
                new SearchRequest(safeTrace, repoFilter.isEmpty() ? null : repoFilter));
        model.addAttribute("searchResponse", searchResponse);
        return "index";
    }

    @PostMapping("/ingest")
    public String ingest(
            @RequestParam("repoSlug") String repoSlug,
            @RequestParam(value = "readOnlyToken", required = false) String readOnlyToken,
            Model model
    ) {
        TenantPrincipal principal = currentPrincipal();
        String trimmed = repoSlug == null ? "" : repoSlug.trim();
        String[] parts = trimmed.split("/");
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            populateDefaults(model, trimmed, "", "ops");
            model.addAttribute("ingestError", "Enter repository as owner/name (for example: spring-projects/spring-boot).");
            return "index";
        }

        try {
            IngestionJobSummary job = ingestionCoordinator.submitBackgroundJob(
                    principal, parts[0].trim(), parts[1].trim(), readOnlyToken);
            populateDefaults(model, job.repoFullName(), "", "ops");
            model.addAttribute("ingestJob", job);
        } catch (RuntimeException ex) {
            populateDefaults(model, trimmed, "", "ops");
            model.addAttribute("ingestError", "Failed to queue job: " + redactionService.redact(ex.getMessage()));
        }
        return "index";
    }

    @PostMapping("/feedback")
    public String submitFeedbackForm(
            @RequestParam("bugRecordId") long bugRecordId,
            @RequestParam("helpful") boolean helpful,
            @RequestParam(value = "stackTrace", required = false) String stackTrace,
            @RequestParam(value = "repository", required = false) String repository,
            Model model
    ) {
        String safeTrace = boundStackTrace(stackTrace);
        String repoFilter = repository == null ? "" : repository.trim();
        try {
            FeedbackResult feedbackResult = feedbackService.submitFeedback(bugRecordId, helpful, safeTrace);
            model.addAttribute("feedbackResult", feedbackResult);
        } catch (FeedbackRateLimitException ex) {
            model.addAttribute("feedbackError", ex.getMessage());
        }

        populateDefaults(model, repoFilter, safeTrace, "search");
        if (!safeTrace.isBlank()) {
            model.addAttribute("searchResponse", searchService.search(
                    new SearchRequest(safeTrace, repoFilter.isEmpty() ? null : repoFilter)));
        }
        return "index";
    }

    private void populateDefaults(Model model, String repository, String stackTrace, String activeTab) {
        TenantPrincipal principal = currentPrincipal();
        List<RepoSummary> repos = repoCatalogRepository.findAccessibleRepos(principal);
        List<BugSummary> bugs = repoCatalogRepository.findAccessibleBugSummaries(principal, 30);

        model.addAttribute("ui", new UiHelper());
        model.addAttribute("repositories", repos);
        model.addAttribute("indexedBugs", bugs);
        model.addAttribute("repository", repository == null ? "" : repository);
        model.addAttribute("stackTrace", stackTrace == null ? "" : stackTrace);
        model.addAttribute("activeTab", activeTab);
        model.addAttribute("llmEnabled", llmProvider.isEnabled());
        model.addAttribute("embeddingsEnabled", embeddingProvider.isEnabled());
        model.addAttribute("currentUser", principal.username());
        model.addAttribute("tenantId", principal.tenantId());
        boolean isAdmin = "ADMIN".equalsIgnoreCase(principal.role())
                || "ROLE_ADMIN".equalsIgnoreCase(principal.role());
        model.addAttribute("isAdmin", isAdmin);
    }

    private String boundStackTrace(String raw) {
        if (raw == null) {
            return "";
        }
        int max = Math.max(1024, properties.security().maxStackTraceChars());
        return raw.length() > max ? raw.substring(0, max) : raw;
    }

    private static TenantPrincipal currentPrincipal() {
        return TenantContext.current()
                .orElse(new TenantPrincipal(1L, 0L, "anonymous", "USER"));
    }
}
