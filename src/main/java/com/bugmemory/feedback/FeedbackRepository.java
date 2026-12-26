package com.bugmemory.feedback;

import java.util.Optional;

public interface FeedbackRepository {

    Optional<Long> findRepoIdForBugRecord(long tenantId, long bugRecordId);

    void insertFeedback(
            long tenantId,
            long repoId,
            Long userId,
            long bugRecordId,
            String queryFingerprint,
            boolean helpful
    );
}
