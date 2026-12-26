package com.bugmemory.ingest;

import com.bugmemory.ingest.GitHubModels.FixLinkCandidate;
import com.bugmemory.ingest.GitHubModels.GitHubCommitDto;
import com.bugmemory.ingest.GitHubModels.GitHubIssueDto;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface IngestionRepository {

    record RepoState(
            long id,
            long tenantId,
            String fullName,
            String encryptedToken,
            String lastEtag,
            Instant lastSyncedAt
    ) {
    }

    record BugChunkTarget(
            long bugRecordId,
            long fixId,
            String issueTitleRedacted,
            String issueBodyRedacted,
            String commitMessageRedacted,
            String diffRedacted
    ) {
    }

    RepoState upsertRepo(long tenantId, String owner, String name, String encryptedToken, String keyVersion);

    long createJob(long tenantId, long repoId, String status);

    void markJobRunning(long tenantId, long jobId);

    void completeJob(long tenantId, long jobId, long repoId, String etag, Instant syncedAt, int recordsProcessed);

    void failJob(long tenantId, long jobId, String errorRedacted);

    long upsertBugRecord(
            long tenantId,
            long repoId,
            String sourceType,
            GitHubIssueDto redactedIssue,
            String exceptionType,
            String traceSignature
    );

    Set<Integer> findKnownIssueNumbers(long tenantId, long repoId);

    Optional<Long> findBugRecordId(long tenantId, long repoId, String sourceType, int githubNumber);

    Optional<Long> upsertFix(
            long tenantId,
            long repoId,
            long bugRecordId,
            FixLinkCandidate link,
            GitHubCommitDto redactedCommit
    );

    void upsertChunk(
            long tenantId,
            long repoId,
            long bugRecordId,
            long fixId,
            int chunkIndex,
            String chunkType,
            String contentRedacted,
            float[] embedding
    );

    List<BugChunkTarget> findFixTargetsForChunking(long tenantId, long repoId);

    Optional<RepoState> findRepoByFullName(long tenantId, String fullName);
}
