package com.bugmemory.ingest;

import com.bugmemory.ingest.GitHubModels.FixLinkCandidate;
import com.bugmemory.ingest.GitHubModels.GitHubCommitDto;
import com.bugmemory.ingest.GitHubModels.GitHubIssueDto;
import com.bugmemory.ingest.GitHubModels.GitHubPullRequestDto;
import com.bugmemory.ingest.GitHubModels.IngestionJobSummary;
import com.bugmemory.ingest.GitHubModels.PaginatedResult;
import com.bugmemory.ingest.GitHubModels.TimelineEventDto;
import com.bugmemory.ingest.IngestionRepository.RepoState;
import com.bugmemory.parse.TraceSignatureService;
import com.bugmemory.parse.TraceSignatureService.TraceSignatureResult;
import com.bugmemory.redact.RedactionService;
import com.bugmemory.security.AuditLogService;
import com.bugmemory.security.TokenCryptoService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Performs idempotent, redacted, incremental GitHub ingestion for a tenant repo.
 */
@Service
public class IngestionService {

    private static final Pattern VALID_SLUG_PART = Pattern.compile("^[A-Za-z0-9_.-]+$");

    private final GitHubApiClient gitHubApiClient;
    private final FixLinker fixLinker;
    private final RedactionService redactionService;
    private final IngestionRepository ingestionRepository;
    private final ChunkingIndexer chunkingIndexer;
    private final TokenCryptoService tokenCryptoService;
    private final AuditLogService auditLogService;
    private final Optional<TraceSignatureService> traceSignatureService;
    private final Clock clock;

    @Autowired
    public IngestionService(
            GitHubApiClient gitHubApiClient,
            FixLinker fixLinker,
            RedactionService redactionService,
            IngestionRepository ingestionRepository,
            ChunkingIndexer chunkingIndexer,
            TokenCryptoService tokenCryptoService,
            AuditLogService auditLogService,
            ObjectProvider<TraceSignatureService> traceSignatureServiceProvider
    ) {
        this(gitHubApiClient, fixLinker, redactionService, ingestionRepository, chunkingIndexer,
                tokenCryptoService, auditLogService,
                Optional.ofNullable(traceSignatureServiceProvider.getIfAvailable()),
                Clock.systemUTC());
    }

    IngestionService(
            GitHubApiClient gitHubApiClient,
            FixLinker fixLinker,
            RedactionService redactionService,
            IngestionRepository ingestionRepository,
            ChunkingIndexer chunkingIndexer,
            TokenCryptoService tokenCryptoService,
            AuditLogService auditLogService,
            Optional<TraceSignatureService> traceSignatureService,
            Clock clock
    ) {
        this.gitHubApiClient = gitHubApiClient;
        this.fixLinker = fixLinker;
        this.redactionService = redactionService;
        this.ingestionRepository = ingestionRepository;
        this.chunkingIndexer = chunkingIndexer;
        this.tokenCryptoService = tokenCryptoService;
        this.auditLogService = auditLogService;
        this.traceSignatureService = traceSignatureService;
        this.clock = clock;
    }

    public IngestionJobSummary ingestRepository(
            long tenantId,
            String actorUsername,
            String owner,
            String repoName,
            String optionalReadOnlyToken
    ) {
        validateSlug(owner, repoName);
        String encryptedToken = (optionalReadOnlyToken != null && !optionalReadOnlyToken.isBlank())
                ? tokenCryptoService.encrypt(optionalReadOnlyToken)
                : null;
        String keyVersion = encryptedToken == null ? null : "v1";

        RepoState repo = ingestionRepository.upsertRepo(tenantId, owner, repoName, encryptedToken, keyVersion);
        long jobId = ingestionRepository.createJob(tenantId, repo.id(), "RUNNING");
        return executeIngestionJob(tenantId, actorUsername, owner, repoName, repo, jobId);
    }

    IngestionJobSummary executeIngestionJob(
            long tenantId,
            String actorUsername,
            String owner,
            String repoName,
            RepoState repo,
            long jobId
    ) {
        String fullName = owner + "/" + repoName;
        Instant runStartedAt = clock.instant();
        ingestionRepository.markJobRunning(tenantId, jobId);

        String decryptedToken = (repo.encryptedToken() != null && !repo.encryptedToken().isBlank())
                ? tokenCryptoService.decrypt(repo.encryptedToken())
                : null;

        try {
            PaginatedResult<GitHubIssueDto> issuesResult = gitHubApiClient.fetchClosedIssues(
                    owner, repoName, repo.lastSyncedAt(), repo.lastEtag(), decryptedToken);

            if (issuesResult.notModified()) {
                ingestionRepository.completeJob(tenantId, jobId, repo.id(), issuesResult.etag(), runStartedAt, 0);
                auditLogService.record(tenantId, actorUsername, "INGEST_REPO", "REPO",
                        String.valueOf(repo.id()), "NOT_MODIFIED", "ETag matched; skipped sync for " + fullName);
                return new IngestionJobSummary(jobId, tenantId, repo.id(), fullName, "COMPLETED", 0, "");
            }

            List<GitHubIssueDto> closedIssues = issuesResult.items();
            List<GitHubPullRequestDto> mergedPrs = gitHubApiClient.fetchMergedPullRequests(
                    owner, repoName, repo.lastSyncedAt(), decryptedToken);
            List<String> recentShas = gitHubApiClient.fetchRecentCommitShas(
                    owner, repoName, repo.lastSyncedAt(), decryptedToken);

            int recordsProcessed = 0;
            for (GitHubIssueDto rawIssue : closedIssues) {
                GitHubIssueDto redacted = redactIssue(rawIssue);
                TraceSignatureResult sig = extractSignature(redacted.title() + "\n" + redacted.body());
                ingestionRepository.upsertBugRecord(
                        tenantId, repo.id(), "ISSUE", redacted, sig.exceptionType(), sig.traceSignature());
                recordsProcessed++;
            }

            Set<String> candidateShas = new LinkedHashSet<>(recentShas);
            for (GitHubPullRequestDto pr : mergedPrs) {
                if (pr.mergeCommitSha() != null && !pr.mergeCommitSha().isBlank()) {
                    candidateShas.add(pr.mergeCommitSha());
                }
            }

            Map<Integer, List<TimelineEventDto>> timelines = new LinkedHashMap<>();
            for (GitHubIssueDto issue : closedIssues) {
                List<TimelineEventDto> events = gitHubApiClient.fetchIssueTimeline(
                        owner, repoName, issue.number(), decryptedToken);
                timelines.put(issue.number(), events);
                for (TimelineEventDto event : events) {
                    if (event.commitId() != null && !event.commitId().isBlank()) {
                        candidateShas.add(event.commitId());
                    }
                    if (event.sourcePrMergeCommitSha() != null && !event.sourcePrMergeCommitSha().isBlank()) {
                        candidateShas.add(event.sourcePrMergeCommitSha());
                    }
                }
            }

            Map<String, GitHubCommitDto> redactedCommitsBySha = new LinkedHashMap<>();
            for (String sha : candidateShas) {
                GitHubCommitDto rawCommit = gitHubApiClient.fetchCommitDetail(owner, repoName, sha, decryptedToken);
                redactedCommitsBySha.put(sha, redactCommit(rawCommit));
            }

            List<GitHubIssueDto> allKnownIssues = buildKnownIssues(tenantId, repo.id(), closedIssues);
            List<FixLinkCandidate> links = fixLinker.extractExplicitLinks(
                    fullName, allKnownIssues, timelines, mergedPrs, new ArrayList<>(redactedCommitsBySha.values()));

            for (FixLinkCandidate link : links) {
                Optional<Long> bugId = ingestionRepository.findBugRecordId(
                        tenantId, repo.id(), "ISSUE", link.issueNumber());
                if (bugId.isEmpty()) {
                    continue;
                }
                GitHubCommitDto commit = redactedCommitsBySha.get(link.commitSha());
                if (commit == null) {
                    commit = redactCommit(gitHubApiClient.fetchCommitDetail(
                            owner, repoName, link.commitSha(), decryptedToken));
                    redactedCommitsBySha.put(link.commitSha(), commit);
                }
                ingestionRepository.upsertFix(tenantId, repo.id(), bugId.get(), link, commit);
            }

            chunkingIndexer.indexRepositoryChunks(tenantId, repo.id());
            ingestionRepository.completeJob(
                    tenantId, jobId, repo.id(), issuesResult.etag(), runStartedAt, recordsProcessed);

            auditLogService.record(tenantId, actorUsername, "INGEST_REPO", "REPO",
                    String.valueOf(repo.id()), "COMPLETED",
                    "Synced " + fullName + " issues=" + recordsProcessed + " links=" + links.size());

            return new IngestionJobSummary(jobId, tenantId, repo.id(), fullName, "COMPLETED", recordsProcessed, "");
        } catch (RuntimeException ex) {
            String safeError = redactionService.redact(ex.getMessage());
            ingestionRepository.failJob(tenantId, jobId, safeError);
            auditLogService.record(tenantId, actorUsername, "INGEST_REPO", "REPO",
                    String.valueOf(repo.id()), "FAILED", safeError);
            throw ex;
        }
    }

    private List<GitHubIssueDto> buildKnownIssues(long tenantId, long repoId, List<GitHubIssueDto> newlyFetched) {
        Map<Integer, GitHubIssueDto> byNumber = new LinkedHashMap<>();
        for (GitHubIssueDto issue : newlyFetched) {
            byNumber.put(issue.number(), issue);
        }
        for (Integer known : ingestionRepository.findKnownIssueNumbers(tenantId, repoId)) {
            byNumber.putIfAbsent(known, new GitHubIssueDto(known, "", "", "closed", "", null));
        }
        return new ArrayList<>(byNumber.values());
    }

    private TraceSignatureResult extractSignature(String redactedText) {
        return traceSignatureService
                .map(svc -> svc.extractSignature(redactedText))
                .orElse(new TraceSignatureResult(null, null));
    }

    private GitHubIssueDto redactIssue(GitHubIssueDto issue) {
        return new GitHubIssueDto(
                issue.number(),
                redactionService.redact(issue.title()),
                redactionService.redact(issue.body()),
                issue.state(),
                issue.htmlUrl(),
                issue.updatedAt()
        );
    }

    private GitHubCommitDto redactCommit(GitHubCommitDto commit) {
        return new GitHubCommitDto(
                commit.sha(),
                redactionService.redact(commit.message()),
                redactionService.redact(commit.diff()),
                commit.changedFiles(),
                commit.htmlUrl(),
                commit.committedAt()
        );
    }

    public static void validateSlug(String owner, String repo) {
        if (owner == null || !VALID_SLUG_PART.matcher(owner).matches()
                || repo == null || !VALID_SLUG_PART.matcher(repo).matches()) {
            throw new IllegalArgumentException("Invalid GitHub repository owner or name");
        }
    }
}
