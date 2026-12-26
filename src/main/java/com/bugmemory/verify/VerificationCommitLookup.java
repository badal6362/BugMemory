package com.bugmemory.verify;

/**
 * Verifies against persisted repository records that a cited commit URL
 * belongs to a real commit of the configured repository.
 */
public interface VerificationCommitLookup {

    boolean isVerifiedRepoCommit(long tenantId, long repoId, String commitUrl, String commitSha);
}
