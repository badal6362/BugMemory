package com.bugmemory.search;

import com.bugmemory.search.SearchModels.BugCandidateRow;
import com.bugmemory.search.SearchModels.StaleFixInfo;
import org.springframework.stereotype.Service;

/**
 * Checks whether files touched by a historical fix have been modified by newer
 * commits in the same repository, flagging potentially stale fixes.
 */
@Service
public class StaleFixDetector {

    private final SearchStore searchStore;

    public StaleFixDetector(SearchStore searchStore) {
        this.searchStore = searchStore;
    }

    public StaleFixInfo detect(long tenantId, BugCandidateRow candidate) {
        if (candidate.committedAt() == null || candidate.changedFiles() == null || candidate.changedFiles().isEmpty()) {
            return StaleFixInfo.fresh();
        }
        int newerCount = searchStore.countNewerCommitsTouchingFiles(
                tenantId, candidate.repoId(), candidate.committedAt(), candidate.changedFiles());
        if (newerCount <= 0) {
            return StaleFixInfo.fresh();
        }
        String warning = "Stale fix warning: " + newerCount
                + " newer fix commit(s) modified file(s) touched by this fix ("
                + String.join(", ", candidate.changedFiles().stream().limit(3).toList()) + ").";
        return new StaleFixInfo(true, newerCount, candidate.changedFiles(), warning);
    }
}
