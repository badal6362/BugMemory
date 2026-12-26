package com.bugmemory.search;

import com.bugmemory.search.SearchModels.BugCandidateRow;
import com.bugmemory.search.SearchModels.RetrievedChunk;
import com.bugmemory.security.TenantContext.TenantPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public interface SearchStore {

    List<BugCandidateRow> findBySignature(
            TenantPrincipal principal,
            String repositoryFullName,
            String traceSignature,
            String exceptionType,
            int limit,
            Long excludeBugRecordId,
            String excludeCommitSha
    );

    List<BugCandidateRow> findByKeyword(
            TenantPrincipal principal,
            String repositoryFullName,
            String orTsQuery,
            int limit,
            Long excludeBugRecordId,
            String excludeCommitSha
    );

    List<BugCandidateRow> findByVector(
            TenantPrincipal principal,
            String repositoryFullName,
            float[] queryEmbedding,
            int limit,
            Long excludeBugRecordId,
            String excludeCommitSha
    );

    List<RetrievedChunk> findChunksForBugRecord(long tenantId, long bugRecordId);

    Map<Long, long[]> findFeedbackCounts(long tenantId, List<Long> bugRecordIds);

    int countNewerCommitsTouchingFiles(
            long tenantId,
            long repoId,
            Instant committedAt,
            List<String> changedFiles
    );
}
