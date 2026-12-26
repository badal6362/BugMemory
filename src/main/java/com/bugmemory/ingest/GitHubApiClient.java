package com.bugmemory.ingest;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.ingest.GitHubModels.GitHubCommitDto;
import com.bugmemory.ingest.GitHubModels.GitHubIssueDto;
import com.bugmemory.ingest.GitHubModels.GitHubPullRequestDto;
import com.bugmemory.ingest.GitHubModels.PaginatedResult;
import com.bugmemory.ingest.GitHubModels.TimelineEventDto;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * GitHub REST API client supporting host allowlisting, Link-header pagination,
 * conditional ETags ({@code If-None-Match}), rate-limit backoff, incremental
 * {@code updated_at} sync, and bounded body/diff sizes.
 */
@Component
public class GitHubApiClient {

    private static final Pattern NEXT_LINK_PATTERN = Pattern.compile("<([^>]+)>;\\s*rel=\"next\"");
    private static final int MAX_RETRIES = 3;
    private static final long MAX_RATE_LIMIT_WAIT_SECONDS = 60L;

    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final BugMemoryProperties properties;
    private final GitHubHostValidator hostValidator;
    private final Clock clock;
    private final Sleeper sleeper;

    @Autowired
    public GitHubApiClient(
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper,
            BugMemoryProperties properties,
            GitHubHostValidator hostValidator
    ) {
        this(restClientBuilder, objectMapper, properties, hostValidator, Clock.systemUTC(),
                duration -> Thread.sleep(duration.toMillis()));
    }

    GitHubApiClient(
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper,
            BugMemoryProperties properties,
            GitHubHostValidator hostValidator,
            Clock clock,
            Sleeper sleeper
    ) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.hostValidator = hostValidator;
        this.clock = clock;
        this.sleeper = sleeper;
        this.restClient = restClientBuilder
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .defaultHeader(HttpHeaders.USER_AGENT, "BugMemory/0.2")
                .build();
    }

    public PaginatedResult<GitHubIssueDto> fetchClosedIssues(
            String owner,
            String repo,
            Instant since,
            String previousEtag,
            String tokenOverride
    ) {
        UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromUriString(properties.github().baseUrl())
                .pathSegment("repos", owner, repo, "issues")
                .queryParam("state", "closed")
                .queryParam("sort", "updated")
                .queryParam("direction", "asc")
                .queryParam("per_page", 100);
        if (since != null) {
            uriBuilder.queryParam("since", since.toString());
        }

        List<GitHubIssueDto> results = new ArrayList<>();
        int maxBody = Math.max(500, properties.github().maxBodyChars());
        PaginationState state = paginate(uriBuilder.build().toUri(), previousEtag, tokenOverride, page -> {
            for (JsonNode node : page) {
                if (node.hasNonNull("pull_request")) {
                    continue;
                }
                results.add(new GitHubIssueDto(
                        node.path("number").asInt(),
                        cap(node.path("title").asString(""), 500),
                        cap(node.path("body").asString(""), maxBody),
                        node.path("state").asString("closed"),
                        node.path("html_url").asString(""),
                        parseInstant(node.path("updated_at").asString(null))
                ));
            }
            return true;
        });

        return new PaginatedResult<>(results, state.firstPageEtag(), state.notModified());
    }

    public List<GitHubPullRequestDto> fetchMergedPullRequests(
            String owner,
            String repo,
            Instant updatedSince,
            String tokenOverride
    ) {
        URI initial = UriComponentsBuilder.fromUriString(properties.github().baseUrl())
                .pathSegment("repos", owner, repo, "pulls")
                .queryParam("state", "closed")
                .queryParam("sort", "updated")
                .queryParam("direction", "desc")
                .queryParam("per_page", 100)
                .build()
                .toUri();

        List<GitHubPullRequestDto> results = new ArrayList<>();
        int maxBody = Math.max(500, properties.github().maxBodyChars());
        paginate(initial, null, tokenOverride, page -> {
            for (JsonNode node : page) {
                Instant updatedAt = parseInstant(node.path("updated_at").asString(null));
                if (updatedSince != null && updatedAt != null && !updatedAt.isAfter(updatedSince)) {
                    return false;
                }
                Instant mergedAt = parseInstant(node.path("merged_at").asString(null));
                if (mergedAt == null) {
                    continue;
                }
                results.add(new GitHubPullRequestDto(
                        node.path("number").asInt(),
                        cap(node.path("title").asString(""), 500),
                        cap(node.path("body").asString(""), maxBody),
                        node.path("state").asString("closed"),
                        mergedAt,
                        emptyToNull(node.path("merge_commit_sha").asString(null)),
                        node.path("html_url").asString(""),
                        updatedAt
                ));
            }
            return true;
        });
        return results;
    }

    public List<TimelineEventDto> fetchIssueTimeline(
            String owner,
            String repo,
            int issueNumber,
            String tokenOverride
    ) {
        URI initial = UriComponentsBuilder.fromUriString(properties.github().baseUrl())
                .pathSegment("repos", owner, repo, "issues", String.valueOf(issueNumber), "timeline")
                .queryParam("per_page", 100)
                .build()
                .toUri();

        List<TimelineEventDto> events = new ArrayList<>();
        paginate(initial, null, tokenOverride, page -> {
            for (JsonNode node : page) {
                String event = node.path("event").asString("");
                String commitId = emptyToNull(node.path("commit_id").asString(null));

                Integer prNumber = null;
                String repoFullName = null;
                Boolean prMerged = null;
                String mergeCommitSha = null;

                JsonNode sourceIssue = node.path("source").path("issue");
                if (!sourceIssue.isMissingNode() && sourceIssue.hasNonNull("pull_request")) {
                    prNumber = sourceIssue.path("number").asInt();
                    repoFullName = emptyToNull(sourceIssue.path("repository").path("full_name").asString(null));
                    if (repoFullName == null) {
                        repoFullName = extractRepoFromUrl(sourceIssue.path("repository_url").asString(null));
                    }
                    JsonNode prNode = sourceIssue.path("pull_request");
                    prMerged = prNode.hasNonNull("merged_at");
                    mergeCommitSha = emptyToNull(prNode.path("merge_commit_sha").asString(null));
                }

                events.add(new TimelineEventDto(
                        event, commitId, prNumber, repoFullName, prMerged, mergeCommitSha));
            }
            return true;
        });
        return events;
    }

    public List<String> fetchRecentCommitShas(
            String owner,
            String repo,
            Instant since,
            String tokenOverride
    ) {
        UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromUriString(properties.github().baseUrl())
                .pathSegment("repos", owner, repo, "commits")
                .queryParam("per_page", 100);
        if (since != null) {
            uriBuilder.queryParam("since", since.toString());
        }
        List<String> shas = new ArrayList<>();
        paginate(uriBuilder.build().toUri(), null, tokenOverride, page -> {
            for (JsonNode node : page) {
                String sha = emptyToNull(node.path("sha").asString(null));
                if (sha != null) {
                    shas.add(sha);
                }
            }
            return true;
        });
        return shas;
    }

    public GitHubCommitDto fetchCommitDetail(
            String owner,
            String repo,
            String sha,
            String tokenOverride
    ) {
        URI uri = UriComponentsBuilder.fromUriString(properties.github().baseUrl())
                .pathSegment("repos", owner, repo, "commits", sha)
                .build()
                .toUri();
        ResponseEntity<String> response = executeWithRateLimit(uri, null, tokenOverride);
        JsonNode root = parseTree(response.getBody());
        String message = cap(root.path("commit").path("message").asString(""), Math.max(500, properties.github().maxBodyChars()));
        Instant committedAt = parseInstant(root.path("commit").path("committer").path("date").asString(null));
        String htmlUrl = root.path("html_url").asString("");

        List<String> changedFiles = new ArrayList<>();
        StringBuilder diffBuilder = new StringBuilder();
        int maxDiffChars = Math.max(1000, properties.github().maxDiffChars());

        for (JsonNode file : root.path("files")) {
            String filename = file.path("filename").asString("");
            if (!filename.isBlank()) {
                changedFiles.add(filename);
            }
            String patch = file.path("patch").asString("");
            if (!patch.isBlank() && diffBuilder.length() < maxDiffChars) {
                if (diffBuilder.length() > 0) {
                    diffBuilder.append('\n');
                }
                diffBuilder.append("--- ").append(filename).append('\n').append(patch);
            }
        }

        String diff = cap(diffBuilder.toString(), maxDiffChars);
        return new GitHubCommitDto(
                root.path("sha").asString(sha),
                message,
                diff,
                changedFiles,
                htmlUrl,
                committedAt
        );
    }

    @FunctionalInterface
    private interface PageProcessor {
        boolean process(JsonNode pageArray);
    }

    private record PaginationState(String firstPageEtag, boolean notModified) {
    }

    private PaginationState paginate(
            URI initialUri,
            String firstPageEtag,
            String tokenOverride,
            PageProcessor processor
    ) {
        URI next = initialUri;
        int maxPages = Math.max(1, properties.github().maxPagesPerRun());
        int pageCount = 0;
        String capturedEtag = firstPageEtag;

        while (next != null && pageCount < maxPages) {
            pageCount++;
            String etagHeader = pageCount == 1 ? firstPageEtag : null;
            ResponseEntity<String> response = executeWithRateLimit(next, etagHeader, tokenOverride);

            if (pageCount == 1) {
                String respEtag = response.getHeaders().getFirst(HttpHeaders.ETAG);
                if (respEtag != null && !respEtag.isBlank()) {
                    capturedEtag = respEtag;
                }
                if (response.getStatusCode().value() == HttpStatus.NOT_MODIFIED.value()) {
                    return new PaginationState(capturedEtag, true);
                }
            }

            JsonNode array = parseTree(response.getBody());
            if (!array.isArray() || array.isEmpty()) {
                break;
            }
            if (!processor.process(array)) {
                break;
            }
            next = extractNextLink(response.getHeaders().getFirst(HttpHeaders.LINK));
        }

        return new PaginationState(capturedEtag, false);
    }

    private ResponseEntity<String> executeWithRateLimit(URI uri, String ifNoneMatch, String tokenOverride) {
        hostValidator.validateUri(uri);

        String effectiveToken = (tokenOverride != null && !tokenOverride.isBlank())
                ? tokenOverride.trim()
                : properties.github().token();

        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                RestClient.RequestHeadersSpec<?> spec = restClient.get().uri(uri);
                if (effectiveToken != null && !effectiveToken.isBlank()) {
                    spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + effectiveToken);
                }
                if (ifNoneMatch != null && !ifNoneMatch.isBlank()) {
                    spec = spec.header(HttpHeaders.IF_NONE_MATCH, ifNoneMatch);
                }
                ResponseEntity<String> response = spec.retrieve().toEntity(String.class);
                maybePauseOnExhaustedQuota(response.getHeaders());
                return response;
            } catch (HttpClientErrorException ex) {
                HttpStatusCode status = ex.getStatusCode();
                if ((status.value() == 403 || status.value() == 429) && attempt < MAX_RETRIES) {
                    Duration delay = computeRetryDelay(ex.getResponseHeaders(), attempt);
                    if (delay.getSeconds() > MAX_RATE_LIMIT_WAIT_SECONDS) {
                        throw new GitHubRateLimitException(
                                "GitHub rate limit reset exceeds max wait (" + delay.getSeconds() + "s)", ex);
                    }
                    sleepQuietly(delay);
                    continue;
                }
                if (status.value() == 403 || status.value() == 429) {
                    throw new GitHubRateLimitException("GitHub rate limit exceeded for " + uri, ex);
                }
                throw ex;
            }
        }
        throw new GitHubRateLimitException("Failed GitHub API request after retries: " + uri);
    }

    private void maybePauseOnExhaustedQuota(HttpHeaders headers) {
        String remaining = headers.getFirst("X-RateLimit-Remaining");
        if ("0".equals(remaining)) {
            Duration delay = computeRetryDelay(headers, 1);
            if (!delay.isZero() && !delay.isNegative() && delay.getSeconds() <= MAX_RATE_LIMIT_WAIT_SECONDS) {
                sleepQuietly(delay);
            }
        }
    }

    private Duration computeRetryDelay(HttpHeaders headers, int attempt) {
        if (headers != null) {
            String retryAfter = headers.getFirst(HttpHeaders.RETRY_AFTER);
            if (retryAfter != null && !retryAfter.isBlank()) {
                try {
                    return Duration.ofSeconds(Math.max(1L, Long.parseLong(retryAfter.trim())));
                } catch (NumberFormatException ignored) {
                    // Fall through to X-RateLimit-Reset
                }
            }
            String resetHeader = headers.getFirst("X-RateLimit-Reset");
            if (resetHeader != null && !resetHeader.isBlank()) {
                try {
                    long resetEpoch = Long.parseLong(resetHeader.trim());
                    long waitSeconds = Math.max(1L, resetEpoch - clock.instant().getEpochSecond() + 1L);
                    return Duration.ofSeconds(waitSeconds);
                } catch (NumberFormatException ignored) {
                    // Fall through to exponential backoff
                }
            }
        }
        return Duration.ofSeconds(1L << (attempt - 1));
    }

    private void sleepQuietly(Duration duration) {
        try {
            sleeper.sleep(duration);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new GitHubRateLimitException("Interrupted while waiting for GitHub rate limit reset", ex);
        }
    }

    private JsonNode parseTree(String body) {
        if (body == null || body.isBlank()) {
            return objectMapper.createArrayNode();
        }
        return objectMapper.readTree(body);
    }

    private URI extractNextLink(String linkHeader) {
        if (linkHeader == null || linkHeader.isBlank()) {
            return null;
        }
        Matcher matcher = NEXT_LINK_PATTERN.matcher(linkHeader);
        if (matcher.find()) {
            URI next = URI.create(matcher.group(1));
            hostValidator.validateUri(next);
            return next;
        }
        return null;
    }

    private static String cap(String text, int maxChars) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text.length() > maxChars ? text.substring(0, maxChars) + "\n...[truncated]" : text;
    }

    private static Instant parseInstant(String iso) {
        return (iso == null || iso.isBlank()) ? null : Instant.parse(iso);
    }

    private static String emptyToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }

    private static String extractRepoFromUrl(String repoUrl) {
        if (repoUrl == null || repoUrl.isBlank()) {
            return null;
        }
        int marker = repoUrl.indexOf("/repos/");
        return marker >= 0 ? repoUrl.substring(marker + "/repos/".length()) : null;
    }
}
